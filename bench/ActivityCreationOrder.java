import com.sun.source.tree.*;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

/**
 * Local onCreate guard for decor access before activity content. This follows same-class
 * helpers, not registered lifecycle observers or Android's calls inside super.onCreate.
 */
public final class ActivityCreationOrder {
    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            String source = new String(System.in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            for (String failure : violations(source)) System.out.println(failure);
            return;
        }
        for (String file : args) {
            for (String failure : violations(java.nio.file.Files.readString(java.nio.file.Path.of(file)))) {
                System.out.println(file + ": " + failure + " before setContentView");
            }
        }
    }

    private static final Set<String> NEEDS_DECOR = Set.of("getInsetsController", "getDecorView",
            "peekDecorView", "getRootWindowInsets", "getWindowInsetsController");

    static List<String> violations(String source) throws Exception {
        JavaFileObject input = new SimpleJavaFileObject(URI.create("string:///Screen.java"),
                JavaFileObject.Kind.SOURCE) {
            @Override public CharSequence getCharContent(boolean ignored) { return source; }
        };
        JavacTask parser = (JavacTask) ToolProvider.getSystemJavaCompiler().getTask(
                null, null, null, List.of("-proc:none"), null, List.of(input));
        List<String> failures = new ArrayList<>();
        for (CompilationUnitTree unit : parser.parse()) {
            new TreeScanner<Void, Void>() {
                @Override public Void visitClass(ClassTree type, Void ignored) {
                    Map<String, List<MethodTree>> methods = new HashMap<>();
                    for (Tree member : type.getMembers()) {
                        if (member instanceof MethodTree method) {
                            methods.computeIfAbsent(method.getName().toString(), key -> new ArrayList<>())
                                    .add(method);
                        }
                    }
                    for (MethodTree create : methods.getOrDefault("onCreate", List.of())) {
                        new Flow(methods, failures, new HashSet<>()).scan(create.getBody(), null);
                    }
                    return super.visitClass(type, ignored);
                }
            }.scan(unit, null);
        }
        return failures;
    }

    /**
     * A conservative local guard, without Android type resolution. Branches must install
     * content on every continuing path. Each possible local overload is checked; switch
     * fallthrough is not inferred. Deferred callbacks do not run at registration.
     */
    private static final class Flow extends TreeScanner<Void, Void> {
        final Map<String, List<MethodTree>> methods;
        final List<String> failures;
        final Set<MethodTree> visiting;
        boolean installed;
        boolean reachable = true;
        boolean returnSeen;
        boolean returnsInstalled = true;

        Flow(Map<String, List<MethodTree>> methods, List<String> failures,
                Set<MethodTree> visiting) {
            this.methods = methods;
            this.failures = failures;
            this.visiting = visiting;
        }

        @Override public Void visitBlock(BlockTree block, Void ignored) {
            for (StatementTree statement : block.getStatements()) {
                if (!reachable) break;
                scan(statement, null);
            }
            return null;
        }

        @Override public Void visitReturn(ReturnTree returned, Void ignored) {
            scan(returned.getExpression(), null);
            returnSeen = true;
            returnsInstalled &= installed;
            reachable = false;
            return null;
        }

        @Override public Void visitMethodInvocation(MethodInvocationTree call, Void ignored) {
            scan(call.getMethodSelect(), null);
            scan(call.getArguments(), null);
            String selection = call.getMethodSelect().toString();
            String name = selection.substring(selection.lastIndexOf('.') + 1);
            if (!installed && NEEDS_DECOR.contains(name)) failures.add(name);
            boolean local = call.getMethodSelect() instanceof IdentifierTree
                    || call.getMethodSelect() instanceof MemberSelectTree member
                    && member.getExpression().toString().equals("this");
            if ((local || selection.equals("super.setContentView"))
                    && name.equals("setContentView")) installed = true;
            boolean after = true;
            boolean found = false;
            for (MethodTree method : local ? methods.getOrDefault(name, List.of())
                    : List.<MethodTree>of()) {
                if (!accepts(method, call.getArguments().size())) continue;
                found = true;
                if (!visiting.add(method)) { after &= installed; continue; }
                Flow helper = new Flow(methods, failures, visiting);
                helper.installed = installed;
                helper.scan(method.getBody(), null);
                after &= (!helper.reachable || helper.installed)
                        && (!helper.returnSeen || helper.returnsInstalled);
                visiting.remove(method);
            }
            if (found) installed = after;
            return null;
        }

        private static boolean accepts(MethodTree method, int arguments) {
            int parameters = method.getParameters().size();
            boolean varargs = parameters > 0
                    && method.getParameters().get(parameters - 1).toString().contains("...");
            return varargs ? arguments >= parameters - 1 : arguments == parameters;
        }

        @Override public Void visitIf(IfTree branch, Void ignored) {
            scan(branch.getCondition(), null);
            boolean before = installed;
            scan(branch.getThenStatement(), null);
            boolean yes = installed;
            boolean yesReachable = reachable;
            installed = before;
            reachable = true;
            scan(branch.getElseStatement(), null);
            installed = (!yesReachable || yes) && (!reachable || installed);
            reachable |= yesReachable;
            return null;
        }

        @Override public Void visitConditionalExpression(ConditionalExpressionTree branch,
                Void ignored) {
            scan(branch.getCondition(), null);
            boolean before = installed;
            scan(branch.getTrueExpression(), null);
            boolean yes = installed;
            installed = before;
            scan(branch.getFalseExpression(), null);
            installed &= yes;
            return null;
        }

        @Override public Void visitBinary(BinaryTree expression, Void ignored) {
            scan(expression.getLeftOperand(), null);
            boolean before = installed;
            scan(expression.getRightOperand(), null);
            if (expression.getKind() == Tree.Kind.CONDITIONAL_AND
                    || expression.getKind() == Tree.Kind.CONDITIONAL_OR) installed = before;
            return null;
        }

        @Override public Void visitSwitch(SwitchTree choice, Void ignored) {
            scan(choice.getExpression(), null);
            scanCases(choice.getCases());
            return null;
        }

        @Override public Void visitSwitchExpression(SwitchExpressionTree choice, Void ignored) {
            scan(choice.getExpression(), null);
            scanCases(choice.getCases());
            return null;
        }

        private void scanCases(List<? extends CaseTree> cases) {
            boolean before = installed;
            for (CaseTree arm : cases) {
                installed = before;
                reachable = true;
                scan(arm, null);
            }
            // A case may break early or fall through: no arm alone proves installation.
            installed = before;
            reachable = true;
        }

        @Override public Void visitWhileLoop(WhileLoopTree loop, Void ignored) {
            scan(loop.getCondition(), null);
            boolean before = installed;
            scan(loop.getStatement(), null);
            installed = before;
            reachable = true;
            return null;
        }

        @Override public Void visitForLoop(ForLoopTree loop, Void ignored) {
            scan(loop.getInitializer(), null);
            scan(loop.getCondition(), null);
            boolean before = installed;
            scan(loop.getStatement(), null);
            scan(loop.getUpdate(), null);
            installed = before;
            reachable = true;
            return null;
        }

        @Override public Void visitEnhancedForLoop(EnhancedForLoopTree loop, Void ignored) {
            scan(loop.getExpression(), null);
            boolean before = installed;
            scan(loop.getStatement(), null);
            installed = before;
            reachable = true;
            return null;
        }

        @Override public Void visitLambdaExpression(LambdaExpressionTree callback, Void ignored) {
            return null;
        }

        @Override public Void visitClass(ClassTree type, Void ignored) { return null; }
    }
}

#!/usr/bin/env python3
"""SDK guard regression tests using instruction addresses as dexdump prints them."""
import unittest
from pathlib import Path
from test_api_level import TABLE, api_level, packed


TABLE = dict(TABLE, **{
    "android/os/Build$VERSION": (1, {("field", "SDK_INT"): 1}, []),
    "android/view/Window": (1, {("method", "setBackgroundBlurRadius(I)V"): 31}, []),
    "android/graphics/RenderEffect": (31, {}, []),
    "android/app/Future": (31, {("field", "FLAG"): 31}, []),
})
SDK = "sget v0, Landroid/os/Build$VERSION;.SDK_INT:I // field@0001"
LIMIT = "const/16 v1, #int 31 // #1f"
CALL = ("invoke-virtual {v2, v3}, Landroid/view/Window;"
        ".setBackgroundBlurRadius:(I)V // method@0002")


def method(code, name="tv/mooncast/a/Glass", handlers=()):
    lines = packed(name)
    lines += [f"010000: 0000 |{at:04x}: {text}" for at, text in enumerate(code)]
    if handlers:
        lines += ["      catches       : 1", "        0x0000 - 0x0005"]
        lines += [f"          {kind} -> 0x{at:04x}" for kind, at in handlers]
    return lines


def missing(*methods):
    classes, references = api_level.read_dump(line for lines in methods for line in lines)
    return api_level.missing_references(TABLE, classes, references, 30)


class ApiGuardsTest(unittest.TestCase):
    def test_the_app_unit_tests_require_the_regressions_of_the_apk_checks(self):
        build = (Path(__file__).resolve().parents[1] / 'app/build.gradle').read_text()
        start = build.index("tasks.register('testApkChecks', Exec)")
        end = build.index("tasks.matching", start)
        task = build[start:end]
        for line in ("'test_api_level', 'test_api_guards'", "'test_compiled_resources'",
                     "commandLine 'python3', '-m', 'unittest'", "ignoreExitValue = true",
                     "executionResult.get().exitValue != 0", "throw new GradleException"):
            self.assertIn(line, task)
        self.assertIn("it.name == 'testDebugUnitTest'", build[end:])
        self.assertIn("dependsOn testApkChecks", build[end:])

    def test_the_real_dex_order_early_return_then_api31_is_guarded(self):
        self.assertFalse(missing(method([
            SDK, LIMIT, "if-ge v0, v1, 0004 // +0002", "return-void", CALL, "return-void"])))

    def test_a_guard_in_the_opposite_branch_is_guarded_too(self):
        self.assertFalse(missing(method([
            SDK, LIMIT, "if-lt v0, v1, 0005 // +0003", CALL, "return-void", "return-void"])))

    def test_a_reversed_comparison_keeps_its_actual_direction(self):
        self.assertFalse(missing(method([
            SDK, LIMIT, "if-gt v1, v0, 0005 // +0003", CALL, "return-void", "return-void"])))
        self.assertTrue(missing(method([
            SDK, LIMIT, "if-lt v1, v0, 0005 // +0003", CALL, "return-void", "return-void"])))

    def test_strict_greater_than_30_is_enough_but_at_least_30_is_not(self):
        for operation, safe in (("gt", True), ("ge", False)):
            found = missing(method([SDK, "const/16 v1, #int 30 // #1e",
                                    f"if-{operation} v0, v1, 0004", "return-void", CALL,
                                    "return-void"]))
            self.assertEqual(safe, not found)

    def test_equality_proves_the_equal_arm_only(self):
        for operation, safe in (("eq", True), ("ne", False)):
            found = missing(method([SDK, LIMIT, f"if-{operation} v0, v1, 0004",
                                    "return-void", CALL, "return-void"]))
            self.assertEqual(safe, not found)

    def test_a_zero_test_does_not_turn_an_unknown_register_into_sdk(self):
        self.assertTrue(missing(method(["if-nez v0, 0002", "return-void", CALL,
                                        "return-void"])))

    def test_moves_preserve_proven_sdk_and_constant_values(self):
        self.assertFalse(missing(method([
            SDK, LIMIT, "move/from16 v4, v0", "move/16 v5, v1", "if-ge v4, v5, 0006",
            "return-void", CALL, "return-void"])))

    def test_replacing_either_compared_register_destroys_the_proof(self):
        for write in ("const/4 v0, #int 4 // #4", "const/4 v1, #int 4 // #4",
                      "move-result v0", "iget v1, v2, Landroid/app/Thing;.x:I // field@0003",
                      "const-wide/16 v0, #long 31 // #1f", "add-int/2addr v0, v2"):
            with self.subTest(write=write):
                self.assertTrue(missing(method([
                    SDK, LIMIT, write, "if-ge v0, v1, 0005", "return-void", CALL,
                    "return-void"])))

    def test_an_unknown_move_source_cannot_keep_a_previous_value(self):
        self.assertTrue(missing(method([
            SDK, LIMIT, "move v1, v7", "if-ge v0, v1, 0005", "return-void", CALL,
            "return-void"])))

    def test_a_field_with_an_sdk_like_name_is_not_the_platform_sdk(self):
        for field in ("Ltv/mooncast/Version;.SDK_INT:I", "Landroid/os/Build$VERSION;.PREVIEW_SDK_INT:I"):
            with self.subTest(field=field):
                self.assertTrue(missing(method([
                    "sget v0, " + field + " // field@0001", LIMIT, "if-ge v0, v1, 0004",
                    "return-void", CALL, "return-void"])))

    def test_a_join_uses_the_least_guarded_incoming_path(self):
        self.assertTrue(missing(method([
            "if-eqz v6, 0006", SDK, LIMIT, "if-ge v0, v1, 0005", "return-void",
            "goto 0006", CALL, "return-void"])))

    def test_distinct_constants_at_a_join_are_no_longer_known(self):
        self.assertTrue(missing(method([
            SDK, "if-eqz v6, 0004", LIMIT, "goto 0005", "const/16 v1, #int 29 // #1d",
            "if-ge v0, v1, 0007", "return-void", CALL, "return-void"])))

    def test_a_backward_edge_recomputes_the_join_to_a_fixed_point(self):
        self.assertTrue(missing(method([
            SDK, LIMIT, "if-eqz v6, 0008", "if-ge v0, v1, 0005", "return-void", CALL,
            "return-void", "return-void", "const/16 v1, #int 29 // #1d", "goto 0003"])))
        self.assertFalse(missing(method([
            SDK, LIMIT, "if-lt v0, v1, 0006", CALL, "if-nez v6, 0003", "return-void",
            "return-void"])))

    def test_exception_handlers_never_inherit_the_guard_from_linear_order(self):
        for kind in ("Ljava/lang/RuntimeException;", "<any>"):
            with self.subTest(kind=kind):
                self.assertTrue(missing(method([
                    SDK, LIMIT, "if-lt v0, v1, 0005", CALL, "return-void", "return-void",
                    "move-exception v4", CALL, "return-void"], handlers=[(kind, 6)])))

    def test_a_handler_can_establish_its_own_guard_after_an_exception(self):
        self.assertFalse(missing(method([
            "return-void", "move-exception v4", SDK, LIMIT, "if-lt v0, v1, 0007", CALL,
            "return-void", "return-void"], handlers=[("<any>", 1)])))

    def test_a_handler_rejoins_guarded_code_without_inheriting_its_bound(self):
        self.assertTrue(missing(method([
            SDK, LIMIT, "if-lt v0, v1, 0005",
            "invoke-virtual {v2}, Ljava/lang/Object;.toString:()Ljava/lang/String; // method@0003",
            "goto 0007", "return-void", "move-exception v4", CALL, "return-void"],
            handlers=[("<any>", 6)])))

    def test_switches_and_malformed_control_flow_grant_no_exemption(self):
        for flow in ("packed-switch v6, 0008", "sparse-switch v6, 0008",
                     "goto 00ff", "if-ge v0, v1, 00ff", "if-unknown v0, v1, 0005"):
            with self.subTest(flow=flow):
                self.assertTrue(missing(method([
                    SDK, LIMIT, "if-ge v0, v1, 0004", "return-void", flow, CALL,
                    "return-void"])))

    def test_method_and_class_names_do_not_grant_exemptions(self):
        guarded = method([SDK, LIMIT, "if-ge v0, v1, 0004", "return-void", CALL,
                          "return-void"], name="tv/mooncast/a/Caller")
        unguarded = method([CALL, "return-void"], name="tv/mooncast/a/Api31")
        self.assertTrue(missing(guarded, unguarded))

    def test_a_guarded_caller_does_not_exempt_an_unguarded_helper(self):
        caller = method([SDK, LIMIT, "if-ge v0, v1, 0004", "return-void",
                         "invoke-static {}, Ltv/mooncast/a/Api31;.work:()V // method@0003",
                         "return-void"], name="tv/mooncast/a/Caller")
        self.assertTrue(missing(caller, method([CALL, "return-void"],
                                               name="tv/mooncast/a/Api31")))

    def test_another_class_at_the_same_guarded_address_is_not_covered(self):
        guarded = [SDK, LIMIT, "if-ge v0, v1, 0004", "return-void", CALL, "return-void"]
        unguarded = ["nop", "nop", "nop", "nop", CALL, "return-void"]
        self.assertTrue(missing(method(guarded, name="tv/mooncast/a/Guarded"),
                                method(unguarded, name="tv/mooncast/a/Unguarded")))

    def test_another_method_at_the_same_guarded_address_is_not_covered(self):
        lines = method([SDK, LIMIT, "if-ge v0, v1, 0004", "return-void", CALL,
                        "return-void"], name="tv/mooncast/a/Glass")
        lines += ["0a9000:          |[0a9000] tv.mooncast.a.Glass.other:()V"]
        unguarded = ["nop", "nop", "nop", "nop", CALL, "return-void"]
        lines += [f"0a9010: 0000 |{at:04x}: {text}" for at, text in enumerate(unguarded)]
        self.assertTrue(missing(lines))

    def test_duplicate_instruction_addresses_do_not_grant_a_guard(self):
        lines = method([SDK, LIMIT, "if-ge v0, v1, 0004", "return-void", CALL, "return-void"])
        lines += ["010010: 0000 |0004: " + CALL]
        self.assertTrue(missing(lines))

    def test_the_same_reference_is_checked_at_each_call_site(self):
        self.assertTrue(missing(method([
            CALL, SDK, LIMIT, "if-ge v0, v1, 0005", "return-void", CALL, "return-void"])))

    def test_class_and_field_references_use_the_guard_too(self):
        references = ["new-instance v2, Landroid/graphics/RenderEffect; // type@0004",
                      "sget v3, Landroid/app/Future;.FLAG:I // field@0005"]
        for reference in references:
            with self.subTest(reference=reference):
                self.assertFalse(missing(method([
                    SDK, LIMIT, "if-ge v0, v1, 0004", "return-void", reference,
                    "return-void"])))
                self.assertTrue(missing(method([reference, "return-void"])))


if __name__ == "__main__":
    unittest.main()

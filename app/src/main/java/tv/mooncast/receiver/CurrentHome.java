package tv.mooncast.receiver;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Binder;
import java.util.List;

/** The selected HOME, not every installed launcher and not a foreground-window oracle. */
final class CurrentHome implements BubblePlacementHub.Home {
    interface Packages {
        String[] forUid(int uid);
        Home selected();
    }
    static final class Home {
        final String packageName;
        final int uid;
        Home(String packageName, int uid) { this.packageName = packageName; this.uid = uid; }
    }
    private final Packages packages;

    CurrentHome(Context context) { this(new AndroidPackages(context.getPackageManager())); }
    CurrentHome(Packages packages) { this.packages = packages; }

    @Override public boolean owns(int uid, String name) {
        String[] names = packages.forUid(uid);
        if (names != null) for (String candidate : names) if (name.equals(candidate)) return true;
        return false;
    }

    @Override public boolean isCurrentHome(int uid, String name) {
        Home home = packages.selected();
        return home != null && home.uid == uid && home.packageName.equals(name);
    }

    @Override public String packageName() {
        Home home = packages.selected();
        return home == null ? null : home.packageName;
    }

    private static final class AndroidPackages implements Packages {
        private final PackageManager packages;
        AndroidPackages(PackageManager packages) { this.packages = packages; }

        @Override public String[] forUid(int uid) {
            long identity = Binder.clearCallingIdentity();
            try { return packages.getPackagesForUid(uid); }
            catch (RuntimeException unavailable) { return null; }
            finally { Binder.restoreCallingIdentity(identity); }
        }

        @Override public Home selected() {
            long identity = Binder.clearCallingIdentity();
            try {
                Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
                ResolveInfo resolved = packages.resolveActivity(intent,
                        PackageManager.MATCH_DEFAULT_ONLY);
                ActivityInfo chosen = resolved == null ? null : resolved.activityInfo;
                if (chosen == null || chosen.applicationInfo == null) return null;
                // No chosen HOME can resolve to Android's chooser. It must also be a real
                // HOME candidate; the chooser is never accepted as a placement authority.
                List<ResolveInfo> candidates = packages.queryIntentActivities(intent,
                        PackageManager.MATCH_DEFAULT_ONLY);
                for (ResolveInfo answer : candidates) {
                    ActivityInfo candidate = answer.activityInfo;
                    if (candidate != null && chosen.packageName.equals(candidate.packageName)
                            && chosen.name.equals(candidate.name)) {
                        return new Home(chosen.packageName, chosen.applicationInfo.uid);
                    }
                }
                return null;
            } catch (RuntimeException unavailable) { return null; }
            finally { Binder.restoreCallingIdentity(identity); }
        }
    }
}

import java.nio.file.Files;
import java.nio.file.Path;
import tv.wanban.service.update.GitHubUpdater;
import tv.wanban.service.update.ReleaseInfo;
import tv.wanban.service.update.UpdateChannel;

/** Executes the production parser snapshot saved with the validated APK. */
public final class VerifyUpdate {
    public static void main(String[] args) throws Exception {
        ReleaseInfo beta = ReleaseInfo.parseList(Files.readString(Path.of(args[0])), UpdateChannel.BETA);
        ReleaseInfo stable = ReleaseInfo.parse(Files.readString(Path.of(args[1])), UpdateChannel.STABLE);
        String target = args[2], previous = args[3], expectedStable = args[4];
        long bytes = Long.parseLong(args[5]);
        String url = args[6];
        boolean prerelease = Boolean.parseBoolean(args[7]);
        if (beta == null || !target.equals(beta.version) || beta.prerelease != prerelease
                || beta.apkSize != bytes || !url.equals(beta.apkUrl)) {
            throw new AssertionError("Production Beta parser did not select the exact published APK");
        }
        if (stable == null || !expectedStable.equals(stable.version) || stable.prerelease) {
            throw new AssertionError("Production stable parser selected an unexpected release");
        }
        if (!previous.isEmpty() && !GitHubUpdater.Result.of(previous, target).newer) {
            throw new AssertionError("Previous version cannot discover this update");
        }
        System.out.println("PASS: production parser, APK URL/size, previous version and channel isolation");
    }
}

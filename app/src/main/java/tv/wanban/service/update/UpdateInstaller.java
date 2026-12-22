package tv.wanban.service.update;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

import java.io.File;
import tv.wanban.arcade.UpdateApkProvider;

/**
 * v0.4.1：把下载好的 APK 交给系统安装器。
 *
 * <p>口径：不做静默安装、不需要 root。Android 8.0 起装「未知来源应用」是按应用授权
 * 的，所以要先看 {@code canRequestPackageInstalls()}，没有授权就把用户送到系统的
 * 「安装未知应用」页面；已授权则直接拉起安装界面（用户在系统界面里确认）。
 *
 * <p>APK 落在应用私有目录，外部安装器读不到，所以通过 {@link UpdateApkProvider}
 * 用 content:// 暴露一个只读文件（不引 androidx，见该类的说明）。
 */
public final class UpdateInstaller {
    /** 与应用清单里 provider 的 authorities 必须一致。 */
    static final String AUTHORITY = UpdateApkProvider.AUTHORITY;
    public static final String MIME_APK = "application/vnd.android.package-archive";

    private UpdateInstaller() {}

    /** 是否需要用户先去系统设置里打开「允许安装未知应用」。 */
    public static boolean needsPermission(Context context) {
        if (context == null) return false;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false;
        try {
            return !context.getPackageManager().canRequestPackageInstalls();
        } catch (Exception ignored) {
            return false;
        }
    }

    /** 跳到本应用的「安装未知应用」授权页。 */
    public static void requestPermission(Context context) {
        if (context == null) return;
        try {
            Intent intent = new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + context.getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Exception ignored) {
            /* 个别电视 ROM 没有这个页面，让用户去设置里手动开；不阻塞流程。 */
        }
    }

    /**
     * 拉起系统安装界面。
     *
     * @return true = 已经发出安装请求；false = 安装包不存在或 ROM 拒绝了 intent
     */
    public static boolean install(Context context, File apk) {
        if (context == null || apk == null || !apk.exists()) return false;
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(UpdateApkProvider.uriFor(), MIME_APK);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            context.startActivity(intent);
            return true;
        } catch (Exception error) {
            return false;
        }
    }
}

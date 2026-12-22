package tv.wanban.arcade;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;
import tv.wanban.service.update.UpdateDownloader;
import tv.wanban.service.update.UpdateInstaller;

/**
 * v0.4.1：只读地把应用私有目录里的更新包暴露给系统安装器。
 *
 * <p>为什么不用 androidx.core 的 {@code FileProvider}：本项目至今依赖只有 JUnit，没引
 * androidx，而离线构建环境里 {@code androidx.core} 的产物并不在 Gradle 缓存里，为了一个
 * 单文件 provider 去拉一个整包依赖不划算也不可靠。这里就实现最小可用的 ContentProvider：
 * 只承认 {@code content://<authority>/wanban-update.apk} 这一个 URI，只允许只读打开，
 * 路径写死，不接受调用方传路径（避免路径穿越）。
 */
public final class UpdateApkProvider extends ContentProvider {
    /** 与应用清单里 provider 的 authorities 保持一致。 */
    public static final String AUTHORITY = "tv.wanban.arcade.updates";
    static final String APK_SEGMENT = UpdateDownloader.APK_NAME;

    public static Uri uriFor() {
        return Uri.parse("content://" + AUTHORITY + "/" + APK_SEGMENT);
    }

    @Override public boolean onCreate() {
        return true;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (uri == null || !APK_SEGMENT.equals(uri.getLastPathSegment())) {
            throw new FileNotFoundException("unknown uri");
        }
        if (mode != null && mode.contains("w")) throw new FileNotFoundException("read only");
        File apk = apkFile(getContext());
        if (apk == null || !apk.exists()) throw new FileNotFoundException("apk missing");
        return ParcelFileDescriptor.open(apk, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public String getType(Uri uri) {
        return UpdateInstaller.MIME_APK;
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
            String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override public int update(Uri uri, ContentValues values, String selection,
            String[] selectionArgs) {
        return 0;
    }

    private static File apkFile(Context context) {
        if (context == null) return null;
        return new File(new File(context.getFilesDir(), UpdateDownloader.DIR), UpdateDownloader.APK_NAME);
    }
}

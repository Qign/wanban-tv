package tv.wanban.service.apps;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.io.File;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 小应用存档（SharedPreferences 键值：{@code save} / {@code bestscore}）与数据目录的归属规则。
 *
 * <p>存档按 app id 命名，与版本目录解耦：更新只换 {@code files/apps/<id>/<version>/}，
 * 从不碰这里，所以历史分数和存档天然保留；只有用户显式移除（{@link AppLibrary#remove}）才清空。
 *
 * <p>命名修正：旧实现把 id 里的 {@code .} 和 {@code -} 都替换成 {@code _}，导致
 * {@code a.b} 与 {@code a-b} 共用同一份存档；新命名保留原字符（id 只含 a-z0-9.-，是合法文件名），
 * 首次访问时把旧文件数据迁到新文件并清掉旧文件。
 */
public final class AppDataStore {
    private static final String PREFIX = "wanban_app_";
    /** 本进程已确认过迁移的 app id，避免每次加载都查旧文件。 */
    private static final Set<String> MIGRATED = new HashSet<String>();

    private AppDataStore() { }

    /** 旧命名（兼容读取用）。 */
    public static String legacyName(String id) {
        return PREFIX + String.valueOf(id).replace('.', '_').replace('-', '_');
    }

    /** 新命名：不再替换字符，id 之间不会撞车。 */
    public static String name(String id) {
        return PREFIX + id;
    }

    /** 将来的文件型小应用数据目录：版本无关，更新与清理旧版本都不会碰。 */
    public static File dataDir(File filesDir, String id) {
        return new File(new File(filesDir, "appdata"), id);
    }

    public static SharedPreferences prefs(Context context, String id) {
        Context app = context.getApplicationContext();
        if (app == null) app = context;
        SharedPreferences current = app.getSharedPreferences(name(id), Context.MODE_PRIVATE);
        migrateLegacy(app, id, current);
        return current;
    }

    /** 把内存缓存里的改动同步刷盘（提交更新 / 回滚切换前调用，保证已提交的分数落盘）。 */
    public static void commit(Context context, String id) {
        prefs(context, id).edit().commit();
    }

    /** 移除小应用时清掉它的全部存档与数据目录（仅卸载走这里，更新不走）。 */
    public static void clear(Context context, String id) {
        Context app = context.getApplicationContext();
        if (app == null) app = context;
        String currentName = name(id);
        String legacy = legacyName(id);
        app.getSharedPreferences(currentName, Context.MODE_PRIVATE).edit().clear().commit();
        app.getSharedPreferences(legacy, Context.MODE_PRIVATE).edit().clear().commit();
        deletePrefsFile(app, currentName);
        if (!legacy.equals(currentName)) deletePrefsFile(app, legacy);
        synchronized (AppFileStore.LOCK) { deleteTree(dataDir(app.getFilesDir(), id)); }
        MIGRATED.remove(id);
    }

    @SuppressWarnings("unchecked")
    private static void migrateLegacy(Context app, String id, SharedPreferences current) {
        if (MIGRATED.contains(id)) return;
        String legacyName = legacyName(id);
        if (legacyName.equals(name(id))) {
            MIGRATED.add(id);
            return;
        }
        SharedPreferences legacy = app.getSharedPreferences(legacyName, Context.MODE_PRIVATE);
        Map<String, ?> all = legacy.getAll();
        if (all != null && !all.isEmpty()) {
            if (current.getAll().isEmpty()) {
                SharedPreferences.Editor editor = current.edit();
                for (Map.Entry<String, ?> row : all.entrySet()) {
                    Object value = row.getValue();
                    if (value instanceof Boolean) editor.putBoolean(row.getKey(), (Boolean) value);
                    else if (value instanceof Integer) editor.putInt(row.getKey(), (Integer) value);
                    else if (value instanceof Long) editor.putLong(row.getKey(), (Long) value);
                    else if (value instanceof Float) editor.putFloat(row.getKey(), (Float) value);
                    else if (value instanceof String) editor.putString(row.getKey(), (String) value);
                    else if (value instanceof Set) {
                        editor.putStringSet(row.getKey(), (Set<String>) value);
                    }
                }
                editor.commit();
            }
            legacy.edit().clear().commit();
            deletePrefsFile(app, legacyName);
        }
        MIGRATED.add(id);
    }

    private static void deletePrefsFile(Context app, String prefsName) {
        if (Build.VERSION.SDK_INT >= 24) {
            app.deleteSharedPreferences(prefsName);
            return;
        }
        File dir = new File(new File(app.getApplicationInfo().dataDir), "shared_prefs");
        File file = new File(dir, prefsName + ".xml");
        if (file.exists()) //noinspection ResultOfMethodCallIgnored
            file.delete();
    }

    private static boolean deleteTree(File root) {
        if (root == null || !root.exists()) return true;
        if (root.isDirectory()) {
            File[] children = root.listFiles();
            if (children != null) for (File child : children) deleteTree(child);
        }
        return root.delete();
    }
}

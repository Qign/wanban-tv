package tv.wanban.service.apps;

import tv.wanban.core.hall.HallCardText;

/**
 * 小应用「已安装版本」与「索引最新版本」的比对规则（纯 Java，无 Android 类型）。
 *
 * <p>线上更新只升不降：active 与索引相等、或 active 比索引还新时都算 READY，
 * 不会把用户已经玩到的新版覆盖成旧版（A-02 / E-08）。
 */
public final class AppUpdatePolicy {
    private AppUpdatePolicy() { }

    /** 没装过 → MISSING；已装且低于索引 → UPDATABLE；相等或高于索引 → READY。 */
    public static int state(String activeVersion, String latestVersion) {
        if (activeVersion == null || activeVersion.isEmpty()) return HallCardText.MISSING;
        if (latestVersion != null && !latestVersion.isEmpty()
                && compareVersion(activeVersion, latestVersion) < 0) {
            return HallCardText.UPDATABLE;
        }
        return HallCardText.READY;
    }

    /** 是否需要下载新包（只有显式低于索引才更新）。 */
    public static boolean shouldUpdate(String activeVersion, String latestVersion) {
        return state(activeVersion, latestVersion) == HallCardText.UPDATABLE;
    }

    /** a.b.c 逐段数字比较；非数字段按 0 计。 */
    public static int compareVersion(String a, String b) {
        String[] left = (a == null ? "" : a).split("\\.");
        String[] right = (b == null ? "" : b).split("\\.");
        for (int i = 0; i < Math.max(left.length, right.length); i++) {
            int l = part(left, i), r = part(right, i);
            if (l != r) return l < r ? -1 : 1;
        }
        return 0;
    }

    private static int part(String[] parts, int index) {
        if (index >= parts.length) return 0;
        try {
            return Integer.parseInt(parts[index].trim());
        } catch (NumberFormatException bad) {
            return 0;
        }
    }
}

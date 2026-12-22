package tv.wanban.sdk;

/** 返回键策略（清单 {@code backPolicy}）。 */
public enum BackPolicy {
    /** 应用自行处理返回键。 */
    INTERNAL("internal"),
    /** 返回到应用首页，再按一次回大厅。 */
    FIRST_PAGE("first-page"),
    /** 直接回大厅（默认）。 */
    HALL("hall");

    public final String value;

    BackPolicy(String value) {
        this.value = value;
    }

    public static BackPolicy parse(String raw) {
        if (raw != null) {
            for (BackPolicy policy : values()) {
                if (policy.value.equals(raw)) return policy;
            }
        }
        return HALL;
    }
}

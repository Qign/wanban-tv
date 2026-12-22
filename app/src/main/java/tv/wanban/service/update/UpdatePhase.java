package tv.wanban.service.update;

/**
 * v0.4.1：版本与更新页的六个状态。
 *
 * <p>口径（用户确认）：更新全程留在页面内，不弹窗。所以「有没有新版本」「在不在下载」
 * 「能不能装」都靠这一个状态枚举驱动同一张卡片的换皮，而不是另开对话框。
 *
 * <pre>
 * IDLE ──检查──▶ CHECKING ──┬─▶ LATEST（已是最新）
 *                           ├─▶ FOUND（有新版本，等用户点「立即下载」）
 *                           └─▶ FAILED（网络/解析异常，可重试）
 * FOUND ──下载──▶ DOWNLOADING ──完成──▶ READY（待安装，可点「安装更新」）
 * DOWNLOADING ──失败──▶ FAILED
 * </pre>
 */
public enum UpdatePhase {
    /** 还没查过（或进程重启后回到这里）。 */
    IDLE,
    /** 正在查 GitHub latest release。 */
    CHECKING,
    /** 远端不高于本地。 */
    LATEST,
    /** 远端比本地新，等用户决定下载。 */
    FOUND,
    /** 下载中，进度写进同一个页面，切 Tab 不丢。 */
    DOWNLOADING,
    /** 安装包已落到应用私有目录，等用户确认安装。 */
    READY,
    /** 检查或下载失败，detail 里是给人看的原因。 */
    FAILED;

    /** 失败态是否值得给一个「重试」入口（失败才给）。 */
    public boolean retryable() {
        return this == FAILED;
    }

    /** 是否已经有可展示的新版本信息（此时卡片换成新版本样式）。 */
    public boolean showsRelease() {
        return this == FOUND || this == DOWNLOADING || this == READY;
    }

    /** 是否正在占用下载通道。 */
    public boolean busy() {
        return this == CHECKING || this == DOWNLOADING;
    }
}

package tv.wanban.sdk;

import java.io.IOException;
import java.io.InputStream;

/**
 * 宿主注入给小应用的上下文，也是唯一的能力入口（SDK v1，见知识库 C-02 第四章）。
 *
 * <p>能力按清单 {@code capabilities} 供给：未声明 save 时写操作为空操作、读返回 null；
 * 未声明 bestscore 时 {@link #bestScore()} 恒为 0；未声明 audio 时 {@link #playAudio(String)} 静默；
 * 未声明 toast 时 {@link #toast(String)} 空操作（SDK v1 兼容新增，default 实现不影响老入口）。
 */
public interface AppContext {
    /** Host implementation exists, regardless of this app's declaration or mute state.
     * Added in host 0.5.5.11; old hosts require catching NoSuchMethodError. */
    default boolean supportsCapability(String name) { return false; }

    /** Host supports the capability AND this package declares it.
     * This is an availability query, not the current volume/device state. */
    default boolean canIUse(String name) { return false; }

    /** capability: players. Null when unavailable. */
    default AppPlayers players() { return null; }
    /** capability: device.info. Fresh immutable snapshot, or null when unavailable. */
    default DeviceInfo deviceInfo() { return null; }
    /** capability: tasks. Null when unavailable. */
    default AppJobs jobs() { return null; }

    /** 设计视口：固定 1280×720，宿主负责缩放到实际画布。 */
    int designWidth();

    int designHeight();

    /** 读包内 {@code assets/<path>}（只读流，调用方负责 close）；越出包根的路径会被拒绝。 */
    InputStream openAsset(String path) throws IOException;

    /** capability: save —— 按小应用 id 隔离的键值存档。 */
    String saveGet(String key);

    void savePut(String key, String value);

    void saveRemove(String key);

    /** capability: bestscore —— 按小应用 id 隔离的最高分。 */
    int bestScore();

    /** 仅当 score 大于当前最高分时刷新。 */
    void submitScore(int score);

    /** capability: audio —— 播放包内 {@code assets/audio/<name>}；不可用或不存在时静默。 */
    void playAudio(String name);

    /**
     * capability: toast —— 把轻提示交给宿主左下角 WeakToast（5s、最多 3 条自动堆叠）。
     * SDK v1 兼容新增：默认空实现，未声明 {@code toast} 能力时静默。
     */
    default void toast(String text) { }

    /** capability: pause.menu. Replaces this session's actions; 1..6 columns. */
    default void setPauseActions(PauseAction[] actions, int columns, AppCallback<String> callback) { }
    /** capability: network. Transport errors use callback.error; HTTP status stays in the response. */
    default AppTask request(HttpRequest request, AppCallback<HttpResponse> callback) { return AppTask.NONE; }
    /** capability: files. Null when unavailable. */
    default AppFiles files() { return null; }
    /** capability: ui. Host owns focus, back, drawing and scrolling. */
    default void showMessage(String title, String message) { }
    default void showConfirm(String title, String message, AppCallback<Boolean> callback) { }
    default void showChoice(String title, String[] options, int selected, AppCallback<Integer> callback) { }
}

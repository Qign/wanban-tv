package tv.wanban.core.hall;

import java.util.ArrayList;
import java.util.List;

/**
 * 0.5.2.7 反馈：左下角弱提示栈（纯 Java，无 Android 依赖，便于单测直测）。
 *
 * <p>规则：最新一条在最下面（不透明度 1.0，黑底 50%），旧消息依次往上叠并更透明（0.65 / 0.35），
 * 最多同时展示 3 条，超出挤掉最旧的一条；每条存活 5 秒。连续推入相同文案时不叠罗汉，只刷新存活时间。
 */
public final class WeakToast {
    public static final int MAX_ITEMS = 3;
    public static final long DURATION_MS = 5000L;
    public static final float[] ALPHA_FACTORS = {1f, 0.65f, 0.35f};

    public static final class Item {
        public final String text;
        public long createdAt;

        Item(String text, long createdAt) {
            this.text = text;
            this.createdAt = createdAt;
        }
    }

    private final List<Item> items = new ArrayList<Item>();

    /** 推入一条消息（空串忽略）；相同最新文案只续期。 */
    public void post(String text, long now) {
        String value = text == null ? "" : text.trim();
        if (value.isEmpty()) return;
        prune(now);
        if (!items.isEmpty() && items.get(0).text.equals(value)) {
            items.get(0).createdAt = now;
            return;
        }
        items.add(0, new Item(value, now));
        while (items.size() > MAX_ITEMS) items.remove(items.size() - 1);
    }

    /** 返回当前仍可见的消息，索引 0 为最新（贴屏幕底边那条）。 */
    public List<Item> visible(long now) {
        prune(now);
        return new ArrayList<Item>(items);
    }

    public boolean hasVisible(long now) {
        prune(now);
        return !items.isEmpty();
    }

    private void prune(long now) {
        for (int i = items.size() - 1; i >= 0; i--) {
            long age = now - items.get(i).createdAt;
            if (age >= DURATION_MS || age < -DURATION_MS) items.remove(i);
        }
    }
}

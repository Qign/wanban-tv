package tv.wanban.core.hall;

import tv.wanban.core.input.FocusModel;

/**
 * 大厅顶栏（我的 / 市场 / 设置 / 搜索）+ 市场源页签行 + 卡片网格的 {@link FocusModel} 适配器。
 *
 * <p>索引空间固定为四段：{@code 0..TAB_COUNT-1} 顶栏 Tab、{@code TAB_COUNT} 搜索按钮、
 * 其后 {@code sourceTabCount()} 个市场源页签、最后是卡片（{@code TOP_ITEM_COUNT + sourceTabCount() + cardIndex}）。
 * 焦点仍存回 {@link HallModel}（{@code tabFocused/searchFocused/sourceTabFocused/cardIndex}），
 * 绘制与既有方向键导航零改动；方向移动、指针悬停与点击、滚轮共用同一套状态。
 */
public final class HallFocusModel implements FocusModel {
    public interface Host {
        int tabAt(float x, float y);
        boolean searchAt(float x, float y);
        int sourceTabAt(float x, float y);
        int sourceTabCount();
        int cardAt(float x, float y);
        void activateTab(int tab);
        void activateSearch();
        void activateCard(int cardIndex);
        boolean scrollBy(float dy);
        void changed();
    }

    /** 顶栏固定项：3 个 Tab + 1 个搜索按钮。 */
    public static final int TOP_ITEM_COUNT = HallModel.TAB_COUNT + 1;
    /** 搜索按钮的焦点下标。 */
    public static final int SEARCH_INDEX = HallModel.TAB_COUNT;

    private final HallModel hall;
    private final Host host;

    public HallFocusModel(HallModel hall, Host host) {
        this.hall = hall;
        this.host = host;
    }

    private int sourceBase() { return TOP_ITEM_COUNT; }

    private int cardBase() { return TOP_ITEM_COUNT + host.sourceTabCount(); }

    @Override public int count() {
        return cardBase() + hall.cardCount();
    }

    @Override public int focus() {
        if (hall.tabFocused()) return hall.searchFocused() ? SEARCH_INDEX : hall.tab();
        if (hall.sourceTabFocused()) return sourceBase() + hall.sourceTab();
        int card = hall.cardIndex();
        if (card < 0 || card >= hall.cardCount()) return -1;
        return cardBase() + card;
    }

    @Override public void focus(int index) {
        if (index < 0 || index >= count()) return;
        int before = focus();
        if (index < HallModel.TAB_COUNT) {
            hall.focusTop(index);
        } else if (index == SEARCH_INDEX) {
            hall.focusTop(SEARCH_INDEX);
        } else if (index < cardBase()) {
            hall.setTabFocused(false);
            hall.selectSourceTab(index - sourceBase());
        } else {
            hall.setSourceTabFocused(false);
            hall.setTabFocused(false);
            hall.setCardIndex(index - cardBase());
        }
        if (focus() != before || hall.tabFocused()) host.changed();
    }

    @Override public boolean move(int dx, int dy) {
        int before = focus();
        if (dx < 0) hall.moveLeft();
        else if (dx > 0) hall.moveRight();
        else if (dy < 0) hall.moveUp();
        else if (dy > 0) hall.moveDown();
        if (focus() == before) return false;
        host.changed();
        return true;
    }

    @Override public boolean activate(int index) {
        if (index < 0 || index >= count()) return false;
        if (index < HallModel.TAB_COUNT) {
            host.activateTab(index);
            host.changed();
            return true;
        }
        if (index == SEARCH_INDEX) {
            host.activateSearch();
            return true;
        }
        if (index < cardBase()) {
            hall.setTabFocused(false);
            hall.selectSourceTab(index - sourceBase());
            host.changed();
            return true;
        }
        int card = index - cardBase();
        if (card < 0 || card >= hall.cardCount()) return false;
        hall.setCardIndex(card);
        host.activateCard(card);
        host.changed();
        return true;
    }

    @Override public int hit(float x, float y) {
        int tab = host.tabAt(x, y);
        if (tab >= 0) return tab;
        if (host.searchAt(x, y)) return SEARCH_INDEX;
        int sub = host.sourceTabAt(x, y);
        if (sub >= 0) return sourceBase() + sub;
        int card = host.cardAt(x, y);
        return card >= 0 ? cardBase() + card : -1;
    }

    @Override public boolean scroll(float dy) {
        return host.scrollBy(dy);
    }
}

package tv.wanban.core.hall;

import tv.wanban.core.input.FocusModel;

/**
 * 大厅三 Tab + 卡片网格的 {@link FocusModel} 适配器（交互协议步骤 2）。
 *
 * <p>索引约定：{@code 0..TAB_COUNT-1} 是顶部导航项，其后 {@code TAB_COUNT + cardIndex}
 * 是卡片项。焦点仍存回 {@link HallModel}（{@code tabFocused} / {@code cardIndex}），
 * 绘制与既有方向键导航零改动；方向移动、指针悬停与点击、滚轮共用同一套状态。
 */
public final class HallFocusModel implements FocusModel {
    public interface Host {
        int tabAt(float x, float y);
        int cardAt(float x, float y);
        void activateTab(int tab);
        void activateCard(int cardIndex);
        boolean scrollBy(float dy);
        void changed();
    }

    private final HallModel hall;
    private final Host host;

    public HallFocusModel(HallModel hall, Host host) {
        this.hall = hall;
        this.host = host;
    }

    @Override public int count() {
        return HallModel.TAB_COUNT + hall.cardCount();
    }

    @Override public int focus() {
        if (hall.tabFocused()) return hall.tab();
        int card = hall.cardIndex();
        if (card < 0 || card >= hall.cardCount()) return -1;
        return HallModel.TAB_COUNT + card;
    }

    @Override public void focus(int index) {
        if (index < 0 || index >= count()) return;
        int before = focus();
        if (index < HallModel.TAB_COUNT) {
            if (hall.tab() != index) hall.setTab(index);
            hall.setTabFocused(true);
        } else {
            hall.setTabFocused(false);
            hall.setCardIndex(index - HallModel.TAB_COUNT);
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
        int card = index - HallModel.TAB_COUNT;
        if (card < 0 || card >= hall.cardCount()) return false;
        hall.setCardIndex(card);
        host.activateCard(card);
        host.changed();
        return true;
    }

    @Override public int hit(float x, float y) {
        int tab = host.tabAt(x, y);
        if (tab >= 0) return tab;
        int card = host.cardAt(x, y);
        return card >= 0 ? HallModel.TAB_COUNT + card : -1;
    }

    @Override public boolean scroll(float dy) {
        return host.scrollBy(dy);
    }
}

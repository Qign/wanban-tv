package tv.wanban.core.search;

import tv.wanban.core.hall.GameCatalog;
import tv.wanban.core.ui.UiTokens;

/** Section-relative geometry, hit testing and focus traversal for every search result. */
public final class SearchResults {
    public static final float VIEW_TOP = 392f * UiTokens.BOARD_TO_DESIGN;
    public static final float VIEW_BOTTOM = 964f * UiTokens.BOARD_TO_DESIGN;
    private static final float FIRST_TITLE = 408f * UiTokens.BOARD_TO_DESIGN;
    private static final float HEAD_GAP = 64f * UiTokens.BOARD_TO_DESIGN;
    private static final float SECTION_GAP = 44f * UiTokens.BOARD_TO_DESIGN;
    private final int installed, market;
    public SearchResults(int installed, int market) {
        this.installed = Math.max(0, installed); this.market = Math.max(0, market);
    }
    public int size() { return installed + market; }
    private static int rows(int count) { return (count + 5) / 6; }
    public float titleY(boolean marketSection) {
        return FIRST_TITLE + (marketSection && installed > 0
                ? HEAD_GAP + rows(installed) * GameCatalog.ROW_H + SECTION_GAP : 0f);
    }
    public int column(int index) { return Math.max(0, index < installed ? index : index - installed) % 6; }
    public float x(int index) { return GameCatalog.CARD_LEFT + GameCatalog.PLATE_INSET + column(index) * GameCatalog.PITCH_X; }
    public float y(int index) {
        int local = index < installed ? index : index - installed;
        return titleY(index >= installed) + HEAD_GAP + Math.max(0, local) / 6 * GameCatalog.ROW_H;
    }
    public float scrollLimit() {
        if (size() == 0) return 0f;
        return Math.max(0f, y(size() - 1) + GameCatalog.ROW_H - VIEW_BOTTOM);
    }
    public float reveal(int index, float scroll) {
        if (size() == 0) return 0f;
        index = Math.max(0, Math.min(size() - 1, index));
        float top = y(index), bottom = top + GameCatalog.ROW_H;
        int local = index < installed ? index : index - installed;
        if (local < 6) top = titleY(index >= installed) - 16f * UiTokens.BOARD_TO_DESIGN;
        if (top - scroll < VIEW_TOP + 8f) scroll = top - VIEW_TOP - 8f;
        if (bottom - scroll > VIEW_BOTTOM) scroll = bottom - VIEW_BOTTOM;
        return Math.max(0f, Math.min(scrollLimit(), scroll));
    }
    public int hit(float x, float y, float scroll) {
        if (y < VIEW_TOP || y > VIEW_BOTTOM) return -1;
        for (int i = 0; i < size(); i++) {
            float left = x(i), top = y(i) - scroll;
            if (x >= left && x <= left + GameCatalog.CARD_W && y >= top && y <= top + GameCatalog.CARD_H) return i;
        }
        return -1;
    }
    public int move(int index, int dx, int dy) {
        if (size() == 0) return 0;
        index = Math.max(0, Math.min(size() - 1, index));
        boolean first = index < installed;
        int start = first ? 0 : installed, count = first ? installed : market;
        int local = index - start, col = local % 6, row = local / 6;
        if (dx != 0) {
            int nextCol = col + dx;
            return nextCol >= 0 && nextCol < 6 && row * 6 + nextCol < count ? index + dx : index;
        }
        if (dy == 0) return index;
        int nextRow = row + dy;
        if (nextRow >= 0 && nextRow < rows(count)) return start + Math.min(count - 1, nextRow * 6 + col);
        if (first && dy > 0 && market > 0) return installed + Math.min(col, market - 1);
        if (!first && dy < 0 && installed > 0) return Math.min(installed - 1, (rows(installed) - 1) * 6 + col);
        return index;
    }
}

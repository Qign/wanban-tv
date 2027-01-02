package tv.wanban.core.hall;

import tv.wanban.core.input.FocusModel;

/**
 * 大厅顶栏（我的 / 市场 / 设置 / 搜索）+ 页头按钮（市场源切换 / 我的直播入口）
 * + 市场源页签行 + 卡片网格的 {@link FocusModel} 适配器。
 *
 * <p>索引空间：{@code 0..TAB_COUNT-1} 顶栏 Tab、{@code TAB_COUNT} 搜索按钮；
 * 我的与市场 Tab 下随后 1 个槽位是页头按钮（直播 / 源切换）；再往后是
 * {@code sourceTabCount()} 个市场源页签；最后是卡片。顶栏与源页签的左右移动只改焦点
 * （{@code focusedTab / focusedSourceTab}），按确认键（或鼠标点击抬起）才真正切换页面 / 源页签。
 */
public final class HallFocusModel implements FocusModel {
    public interface Host {
        int tabAt(float x, float y);
        boolean searchAt(float x, float y);
        /** v0.5.5.3：顶栏音乐条命中（有队列时）。 */
        boolean musicAt(float x, float y);
        boolean sourceButtonAt(float x, float y);
        void activateSourceButton();
        /** v0.5.5.3：打开音乐控制面板。 */
        void activateMusic();
        int sourceTabAt(float x, float y);
        int sourceTabCount();
        int cardAt(float x, float y);
        void activateTab(int tab);
        default void activateEmpty(){}
        default boolean resetEmpty(){return false;}
        default boolean emptySecondary(){return false;}
        default void activateEmptySecondary(){}
        void activateSearch();
        void activateCard(int cardIndex);
        boolean scrollBy(float dy);
        void changed();
        default float scrollOffset() { return 0; }
        default boolean hasQueue() { return false; }
        default boolean discoveryEnabled() { return false; }
        default boolean discoveryAt(float x, float y) { return false; }
        default void activateDiscovery() { }
        default boolean activateSourceTab(int index) { return false; }

    }

    /** 顶栏固定项：3 个 Tab + 音乐条（v0.5.5.3）+ 搜索按钮。 */
    public static final int MUSIC_INDEX = HallModel.MUSIC_INDEX;
    public static final int SEARCH_INDEX = HallModel.SEARCH_INDEX;
    /** 顶栏槽位总数；页头按钮紧随其后（有页头按钮的 Tab 下占下一槽位）。 */
    public static final int TOP_ITEM_COUNT = HallModel.TOP_SLOT_COUNT;

    private final HallModel hall;
    private final Host host;
    private boolean marketShortcut,emptyOther;
    boolean emptyOtherFocused(){return emptyOther&&hall.cardCount()==0&&host.emptySecondary();}
    private int marketIndex() { return cardBase() + hall.cardCount() + (hasDiscovery() ? 1 : 0); }
    boolean marketFocused() {
        return !emptyOtherFocused() && hall.offerMarket() && !hall.tabFocused() && !hall.liveButtonFocused()
                && !discoveryFocused() && (marketShortcut || hall.cardCount() == 0);
    }
    void focusCard(int index) { focus(cardBase() + index); }
    private boolean discoveryFocused;
    private boolean hasDiscovery() { return host.discoveryEnabled() && hasHeadButton(); }
    private int discoveryIndex() { return cardBase() + hall.cardCount(); }
    public boolean discoveryFocused() { return discoveryFocused && hasDiscovery(); }
    public void focusDiscovery() {
        if (!hasDiscovery()) return;
        hall.setTabFocused(false);
        hall.setSourceButtonFocused(false);
        hall.setLiveButtonFocused(false);
        hall.setSourceTabFocused(false);
        marketShortcut = false;
        discoveryFocused = true;
    }


    public HallFocusModel(HallModel hall, Host host) {
        this.hall = hall;
        this.host = host;
    }

    /** 页头按钮在「我的」（直播入口）与「市场」（源切换）都存在，共占同一个焦点槽位。 */
    private boolean hasHeadButton() {
        return hall.tab() == HallModel.TAB_MARKET || hall.tab() == HallModel.TAB_MINE;
    }

    private int sourceTabBase() { return TOP_ITEM_COUNT + (hasHeadButton() ? 1 : 0); }

    private int cardBase() { return sourceTabBase() + host.sourceTabCount(); }

    @Override public int count() {
        return marketIndex() + (hall.offerMarket() ? 1 : 0) + (hall.cardCount()==0&&host.emptySecondary()?1:0);
    }

    @Override public int focus() {
        if(emptyOtherFocused())return marketIndex()+1;
        if (marketFocused()) return marketIndex();
        if (discoveryFocused()) return discoveryIndex();
        if (hall.tabFocused()) {
            if (hall.musicFocused()) return MUSIC_INDEX;
            if (hall.searchFocused()) return SEARCH_INDEX;
            return hall.focusedTab();
        }
        if (hall.sourceButtonFocused() || hall.liveButtonFocused()) {
            return hasHeadButton() ? TOP_ITEM_COUNT : -1;
        }
        if (hall.sourceTabFocused()) return sourceTabBase() + hall.focusedSourceTab();
        int card = hall.cardIndex();
        if (card < 0 || card >= hall.cardCount()) return -1;
        return cardBase() + card;
    }

    @Override public void focus(int index) {
        if (index < 0 || index >= count()) return;
        int before = focus();
        discoveryFocused = false;
        emptyOther=hall.cardCount()==0&&host.emptySecondary()&&index==marketIndex()+1;
        marketShortcut = hall.offerMarket() && index == marketIndex();
        if (marketShortcut||emptyOther) {
            hall.setSourceTabFocused(false);hall.setSourceButtonFocused(false);hall.setLiveButtonFocused(false);
            hall.setTabFocused(false);host.changed();return;
        }
        if (hasDiscovery() && index == discoveryIndex()) {
            focusDiscovery(); host.changed(); return;
        }
        if (index < HallModel.TAB_COUNT || index == SEARCH_INDEX) {
            hall.focusTop(index); /* 只切焦点，不切页面 */
        } else if (index == MUSIC_INDEX) {
            if (!hall.musicSlotAvailable()) return;
            hall.focusTop(MUSIC_INDEX);
        } else if (hasHeadButton() && index == TOP_ITEM_COUNT) {
            hall.setSourceButtonFocused(hall.tab() == HallModel.TAB_MARKET);
            hall.setLiveButtonFocused(hall.tab() == HallModel.TAB_MINE);
        } else if (index >= sourceTabBase() && index < cardBase()) {
            hall.focusSourceTab(index - sourceTabBase());
        } else {
            hall.setSourceTabFocused(false);
            hall.setSourceButtonFocused(false);
            hall.setLiveButtonFocused(false);
            hall.setTabFocused(false);
            hall.setCardIndex(index - cardBase());
        }
        if (focus() != before || hall.tabFocused()) host.changed();
    }

    @Override public boolean move(int dx, int dy) {
        int before = focus();
        HostLayout g=hall.grid();
        if(g!=null&&g.market&&(discoveryFocused()||hall.sourceButtonFocused()||hall.sourceTabFocused())){
            if(hall.newsVisible && hall.sourceTabFocused() && hall.focusedSourceTab()==2) {
                if(dy<0)focus(TOP_ITEM_COUNT);
                else if(dy>0&&hall.cardCount()>0)focusCard(0);
                host.changed();return true;
            }
            if(hall.newsVisible && dy>0){focus(sourceTabBase()+2);host.changed();return true;}
            int visual=hall.sourceButtonFocused()?0:discoveryFocused()?1:hall.focusedSourceTab()+2;
            if(dy<0){focus(hall.tab());}
            else if(dy>0){
                if(hall.cardCount()>0){
                    HostLayout.Box box=marketControl(g,visual);
                    int col=g.pitch<=0?0:Math.round((box.cx()-g.margin-g.icon/2)/g.pitch);
                    focusCard(Math.min(hall.cardCount()-1,Math.max(0,Math.min(hall.columns()-1,col))));
                }else focus(marketIndex());
            }
            else if(dx!=0){int next=Math.max(0,Math.min(1+Math.min(2,host.sourceTabCount()),visual+dx));
                if(next==0)focus(TOP_ITEM_COUNT);else if(next==1)focusDiscovery();else focus(sourceTabBase()+next-2);
            }
            host.changed();return focus()!=before;
        }
        if(g!=null&&g.market&&dy<0&&!hall.tabFocused()&&!marketFocused()&&hall.cardCount()>0
                &&hall.cardIndex()<Math.min(hall.columns(),hall.section(0).count)){
            if(hall.newsVisible){focus(sourceTabBase()+2);host.changed();return true;}
            float x=hall.cardX(hall.cardIndex())+g.icon/2,distance=Float.MAX_VALUE;int nearest=0;
            for(int i=0;i<2+host.sourceTabCount();i++){float d=Math.abs(marketControl(g,i).cx()-x);if(d<distance){distance=d;nearest=i;}}
            if(nearest==0)focus(TOP_ITEM_COUNT);else if(nearest==1)focusDiscovery();else focus(sourceTabBase()+nearest-2);
            host.changed();return true;
        }
        if(emptyOtherFocused()){
            if(dx<0)focus(marketIndex());else if(dy<0)focus(TOP_ITEM_COUNT);else return false;return true;
        }
        if (marketFocused()) {
            if(dx>0&&hall.cardCount()==0&&host.emptySecondary()){focus(marketIndex()+1);return true;}
            if (dy < 0) focus(TOP_ITEM_COUNT);
            else if (dx < 0 && hall.cardCount() > 0) focusCard(hall.cardCount() - 1);
            else return false;
            return true;
        }
        if (hall.offerMarket() && dx > 0 && before == cardBase() + hall.cardCount() - 1
                && hall.cardCount() > 0) {
            focus(marketIndex()); return true;
        }
        marketShortcut = false;
        if (discoveryFocused()) {
            if (dx < 0) return false;
            discoveryFocused = false;
            if (dy < 0) hall.focusTop(hall.tab());
            else if (dy > 0 && hall.cardCount() > 0) { hall.setTabFocused(false); hall.setCardIndex(0); }
            else if (hall.tab() == HallModel.TAB_MINE) hall.setLiveButtonFocused(true);
            else hall.setSourceButtonFocused(true);
            host.changed(); return true;
        }
        if (hasDiscovery() && dx < 0 && (hall.sourceButtonFocused() || hall.liveButtonFocused())) {
            focusDiscovery(); host.changed(); return true;
        }
        discoveryFocused = false;
        if (dx < 0) hall.moveLeft();
        else if (dx > 0) hall.moveRight();
        else if (dy < 0) hall.moveUp();
        else if (dy > 0) hall.moveDown();
        if (focus() == before) return false;
        host.changed();
        return true;
    }
    private void focusControl(int visual){if(visual==0)focus(TOP_ITEM_COUNT);else if(visual==1)focusDiscovery();else focus(sourceTabBase()+visual-2);host.changed();}
    private HostLayout.Box marketControl(HostLayout layout,int visual) {
        return visual==0?layout.live:visual==1?layout.filter:layout.tool(visual-2);
    }

    @Override public boolean activate(int index) {
        if (index < 0 || index >= count()) return false;
        if (hasDiscovery() && index == discoveryIndex()) {
            focusDiscovery(); host.activateDiscovery(); return true;
        }
        marketShortcut = false;
        if(hall.cardCount()==0&&host.emptySecondary()&&index==marketIndex()+1){host.activateEmptySecondary();host.changed();return true;}
        if (hall.offerMarket() && index == marketIndex()) {
            if(hall.tab()==HallModel.TAB_MARKET||host.resetEmpty())host.activateEmpty();else host.activateTab(HallModel.TAB_MARKET); host.changed(); return true;
        }
        discoveryFocused = false;
        if (index < HallModel.TAB_COUNT) {
            hall.focusTop(index);
            host.activateTab(index);
            host.changed();
            return true;
        }
        if (index == MUSIC_INDEX) {
            if (!hall.musicSlotAvailable()) return false;
            hall.focusTop(MUSIC_INDEX);
            host.activateMusic();
            host.changed();
            return true;
        }
        if (index == SEARCH_INDEX) {
            host.activateSearch();
            return true;
        }
        if (hasHeadButton() && index == TOP_ITEM_COUNT) {
            hall.setSourceButtonFocused(hall.tab() == HallModel.TAB_MARKET);
            hall.setLiveButtonFocused(hall.tab() == HallModel.TAB_MINE);
            host.activateSourceButton();
            host.changed();
            return true;
        }
        if (index >= sourceTabBase() && index < cardBase()) {
            if (host.activateSourceTab(index-sourceTabBase())) return true;
            hall.selectSourceTab(index - sourceTabBase());
            hall.setSourceTabFocused(false);
            hall.setCardIndex(0);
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
        HostLayout g = hall.grid();
        if (g != null) {
            if (!g.inside(x, y)) return -1;
            float contentY = y + host.scrollOffset();
            for (int i = 0; i < g.tabs.length; i++) if (g.tabs[i].hit(x, contentY)) return i;
            if (g.search.hit(x, contentY)) return SEARCH_INDEX;
            if ((host.hasQueue() ? g.music : g.musicSmall).hit(x, contentY)) return MUSIC_INDEX;
            if (hasDiscovery() && g.filter.hit(x, contentY)) return discoveryIndex();
            if (g.live.hit(x, contentY)) return TOP_ITEM_COUNT;
            if (g.market) for(int i=0;i<host.sourceTabCount();i++) if((i==2?g.news():g.tool(i)).hit(x,contentY)) return sourceTabBase()+i;
            if(hall.cardCount()==0&&host.emptySecondary()){
                if(g.emptyPrimary(true).hit(x,contentY))return marketIndex();
                if(g.emptyOther().hit(x,contentY))return marketIndex()+1;
            }else if (hall.offerMarket() && g.market(hall.cardCount()).hit(x, contentY)) return marketIndex();
            int card = host.cardAt(x, y);
            return card >= 0 ? cardBase() + card : -1;
        }
        if (hasDiscovery() && host.discoveryAt(x, y)) return discoveryIndex();
        int tab = host.tabAt(x, y);
        if (tab >= 0) return tab;
        if (hall.musicSlotAvailable() && host.musicAt(x, y)) return MUSIC_INDEX;
        if (host.searchAt(x, y)) return SEARCH_INDEX;
        if (hasHeadButton() && host.sourceButtonAt(x, y)) return TOP_ITEM_COUNT;
        int sub = host.sourceTabAt(x, y);
        if (sub >= 0) return sourceTabBase() + sub;
        int card = host.cardAt(x, y);
        return card >= 0 ? cardBase() + card : -1;
    }

    @Override public boolean scroll(float dy) {
        return host.scrollBy(dy);
    }
}

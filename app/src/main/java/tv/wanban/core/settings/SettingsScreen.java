package tv.wanban.core.settings;

import tv.wanban.arcade.BuildConfig;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.KeyEvent;

import java.io.File;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.core.ui.UiTokens;
import tv.wanban.service.update.ReleaseInfo;
import tv.wanban.service.update.UpdateCenter;
import tv.wanban.service.update.UpdateChannel;
import tv.wanban.service.update.UpdateInstaller;
import tv.wanban.service.update.UpdatePhase;
import tv.wanban.service.update.UpdateState;

/**
 * v0.4.1：设置模块的绘制与按键处理（首页 + 版本与更新子页）。
 *
 * <p>坐标口径：设计稿是 1920×1080，本 View 画布是 1280×720，{@link UiTokens#BOARD_TO_DESIGN}
 * 正好是 2/3，所以这里所有尺寸都按「设计 px」写常量、画之前乘一次系数，跟设计稿逐图层
 * 对得上（sp = dp = 设计px ÷ 2）。
 *
 * <p>版本与更新的四个状态（已是最新 / 发现新版本 / 下载中 / 待安装）是同一页的变体，
 * 全程不弹窗：状态只改卡片内容和按钮文案，焦点位置不动。
 */
public final class SettingsScreen implements UpdateCenter.Listener {
    /* ---------------- 首页（设计 px） ---------------- */
    private static final float HOME_X = 128f;
    private static final float HOME_TITLE_Y = 136f;
    private static final float HOME_SUB_Y = 208f;
    private static final float HOME_LINE_Y = 256f;
    private static final float HOME_LINE_W = 1664f;

    /* v0.4.0.3: TV 3m viewing distance, type scale enlarged (design px, min 20). */
    private static final float TEXT_TITLE = 56f;
    private static final float TEXT_H2 = 40f;
    private static final float TEXT_ROW = 32f;
    private static final float TEXT_DESC = 24f;
    private static final float TEXT_VALUE = 26f;
    private static final float TEXT_BTN = 28f;
    private static final float TEXT_SMALL = 22f;

    /* Left column: category nav card. */
    private static final float NAV_X = 128f;
    private static final float NAV_Y = 300f;
    private static final float NAV_W = 420f;
    private static final float NAV_ITEM_H = 96f;
    private static final float NAV_ITEM_GAP = 16f;
    private static final float NAV_PAD_X = 16f;
    private static final float NAV_PAD_Y = 16f;
    private static final float NAV_TITLE_DX = 30f;
    private static final float NAV_TITLE_DY = 28f;
    private static final float NAV_DESC_DY = 66f;

    /* Right column: category header + rows. */
    private static final float ROW_X = 596f;
    private static final float ROW_Y = 400f;
    private static final float ROW_W = 1196f;
    private static final float ROW_H = 112f;
    private static final float ROW_GAP = 16f;
    private static final float ROW_HEAD_TITLE_Y = 318f;
    private static final float ROW_HEAD_DESC_Y = 360f;
    private static final float ROW_TITLE_DX = 38f;
    private static final float ROW_TITLE_DY = 50f;
    private static final float ROW_DESC_DY = 92f;
    private static final float ROW_VALUE_RIGHT = 1744f;
    private static final float ROW_CHEVRON_X = 1766f;

    private static final float FOOT_X = 596f;
    private static final float FOOT_Y = 1012f;

    /* Update page header. */
    private static final float UPD_LEFT = 128f;
    private static final float UPD_BACK_LABEL_Y = 214f;
    private static final float UPD_PILL_X = 116f;
    private static final float UPD_PILL_Y = 274f;
    private static final float UPD_PILL_W = 200f;
    private static final float UPD_PILL_H = 64f;
    private static final float UPD_ACTIVE_TEXT_Y = 292f;
    private static final float UPD_X = 320f;
    private static final float UPD_BREAD_Y = 136f;
    private static final float UPD_TITLE_Y = 190f;
    private static final float UPD_SUB_Y = 254f;
    private static final float UPD_LINE_Y = 296f;
    private static final float UPD_LINE_W = 1472f;

    /* Current version card. */
    private static final float CARD1_Y = 320f;
    private static final float CARD1_H = 152f;
    private static final float ICON_X = 360f;
    private static final float ICON_Y = 340f;
    private static final float ICON_SIZE = 84f;
    private static final float VER_TEXT_X = 476f;
    private static final float VER_TITLE_Y = 348f;
    private static final float VER_VALUE_Y = 388f;
    private static final float VER_STATUS_Y = 430f;
    private static final float CHECK_X = 1428f;
    private static final float CHECK_Y = 356f;
    private static final float CHECK_W = 344f;
    private static final float CHECK_H = 88f;

    /* New version card: height shrinks with notes, no blank block when empty. */
    private static final float CARD2_GAP = 20f;
    private static final float CARD2_TEXT_X = 360f;
    private static final float REL_LABEL_DY = 36f;
    private static final float REL_TITLE_DY = 74f;
    private static final float REL_META_DY = 114f;
    private static final float REL_NOTE_DY = 158f;
    private static final float REL_NOTE_STEP = 38f;
    private static final float REL_H_COMPACT = 196f;
    private static final float ACTION_DIV_X = 1384f;
    private static final float ACTION_X = 1424f;
    private static final float ACTION_DY = 30f;
    private static final float ACTION_W = 336f;
    private static final float ACTION_H = 96f;

    /* Update settings card: channel / auto check / accelerator. */
    private static final float CARD3_GAP = 20f;
    private static final float CARD3_H = 200f;
    private static final float CH_TITLE_DY = 36f;
    private static final float SEG_X = 360f;
    private static final float SEG_DY = 76f;
    private static final float SEG_W = 520f;
    private static final float SEG_H = 56f;
    private static final float SEG_ACTIVE_W = 256f;
    private static final float CH_HINT_DY = 140f;
    private static final float AUTO_X = 1072f;
    private static final float AUTO_TITLE_DY = 44f;
    private static final float AUTO_HINT_DY = 88f;
    private static final float AUTO_DIV_DY = 136f;
    private static final float TOGGLE_X = 1696f;
    private static final float TOGGLE_DY = 62f;
    private static final float TOGGLE_W = 104f;
    private static final float TOGGLE_H = 46f;
    private static final float PROXY_TITLE_DY = 160f;
    private static final float PROXY_VALUE_RIGHT = 1700f;
    private static final float PROXY_CHEVRON_X = 1762f;
    private static final float CARD_RIGHT = 1792f;

    private static final float HINT_Y = 1056f;

    private final ArcadeView view;
    private final Context context;
    private final UpdateCenter center;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private int screen = SettingsPage.SCREEN_HOME;
    private int focus = SettingsPage.CATEGORY_GENERAL;
    private int category = SettingsPage.CATEGORY_GENERAL;
    private int updateFocus = SettingsPage.FOCUS_CHECK;
    private String hint = "";
    private long hintUntil;

    public SettingsScreen(ArcadeView view, Context context) {
        this.view = view;
        this.context = context;
        this.center = UpdateCenter.get(context);
        center.addListener(this);
    }

    /* ---------------- 状态 ---------------- */

    int screen() {
        return screen;
    }

    boolean onUpdateScreen() {
        return screen == SettingsPage.SCREEN_UPDATE;
    }

    /** 当前所在页面是否处于「更新中/有可安装包」，供返回键与页面切换判断。 */
    boolean updateBusy() {
        UpdateState state = center.state();
        return state.phase == UpdatePhase.DOWNLOADING;
    }

    public void enterHome() {
        screen = SettingsPage.SCREEN_HOME;
        category = SettingsPage.CATEGORY_GENERAL;
        /* 与其它菜单一致：进入设置先落在左栏分类上，OK 才进右侧内容。 */
        focus = SettingsPage.CATEGORY_GENERAL;
        view.invalidate();
    }

    void enterUpdate() {
        screen = SettingsPage.SCREEN_UPDATE;
        category = SettingsPage.CATEGORY_UPDATE;
        updateFocus = SettingsPage.FOCUS_CHECK;
        center.syncReadyFromDisk();
        view.invalidate();
    }

    /** 返回键：更新页回首页，首页不动（交给大厅原有逻辑退出）。 */
    public boolean handleBack() {
        if (screen == SettingsPage.SCREEN_UPDATE) {
            screen = SettingsPage.SCREEN_HOME;
            focus = SettingsPage.CATEGORY_UPDATE;
            view.invalidate();
            return true;
        }
        return false;
    }

    @Override public void onUpdateState(UpdateState state) {
        view.invalidate();
    }

    private void toast(String text) {
        hint = text == null ? "" : text;
        hintUntil = SystemClock.uptimeMillis() + 3200L;
        view.invalidate();
    }

    /* ---------------- 按键 ---------------- */

    public boolean dispatchKey(int action) {
        switch (action) {
            case KeyEvent.KEYCODE_DPAD_UP: return move(-1, 0);
            case KeyEvent.KEYCODE_DPAD_DOWN: return move(1, 0);
            case KeyEvent.KEYCODE_DPAD_LEFT: return move(0, -1);
            case KeyEvent.KEYCODE_DPAD_RIGHT: return move(0, 1);
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                activate();
                return true;
            default:
                return false;
        }
    }

    private boolean move(int dy, int dx) {
        if (screen == SettingsPage.SCREEN_HOME) return moveHome(dy, dx);
        return moveUpdate(dy, dx);
    }

    private boolean moveHome(int dy, int dx) {
        if (SettingsPage.isCategoryFocus(focus)) {
            /* 左栏：上下切换分类；在分类最上方再按上键，焦点交回顶部 tab 行。 */
            if (dx < 0) return true;
            if (dx > 0) {
                focus = SettingsPage.focusOfRow(0);
                view.invalidate();
                return true;
            }
            if (dy < 0 && category == 0) {
                view.settingsFocusTopTab();
                return true;
            }
            int next = category + dy;
            if (next < 0 || next >= SettingsPage.CATEGORY_COUNT) return true;
            category = next;
            focus = next;
            view.invalidate();
            return true;
        }
        /* 右栏：当前分类下的条目。 */
        if (dx < 0) {
            focus = category();
            view.invalidate();
            return true;
        }
        if (dx > 0) return true;
        if (dy != 0) {
            int row = SettingsPage.rowOfFocus(focus) + dy;
            if (row < 0) {
                /* 右栏最上方再按上：先回左栏当前分类，再按上才回顶部 tab。 */
                focus = category();
                view.invalidate();
                return true;
            }
            if (row >= rowCount()) return true;
            focus = SettingsPage.focusOfRow(row);
        }
        view.invalidate();
        return true;
    }

    /** 右栏条目数：通用分类四行，版本与更新分类只有「版本与更新」入口。 */
    private int rowCount() {
        return category() == SettingsPage.CATEGORY_UPDATE ? 1 : SettingsPage.HOME_ROW_COUNT;
    }

    private boolean moveUpdate(int dy, int dx) {
        UpdateState updateState = center.state();
        UpdatePhase phase = updateState.phase;
        if (dx < 0) {
            updateFocus = SettingsPage.FOCUS_BACK;
            view.invalidate();
            return true;
        }
        if (dx > 0 && updateFocus == SettingsPage.FOCUS_BACK) {
            updateFocus = SettingsPage.nextFocus(SettingsPage.FOCUS_CHECK, 1, updateState);
            if (!SettingsPage.focusable(updateFocus, updateState)) updateFocus = SettingsPage.FOCUS_CHECK;
            view.invalidate();
            return true;
        }
        if (dy != 0 && updateFocus != SettingsPage.FOCUS_BACK) {
            int next = SettingsPage.nextFocus(updateFocus, dy, updateState);
            if (next != updateFocus) {
                updateFocus = next;
                view.invalidate();
            }
        }
        return true;
    }

    private void activate() {
        if (screen == SettingsPage.SCREEN_HOME) {
            activateHome();
            return;
        }
        activateUpdate();
    }

    private void activateHome() {
        if (SettingsPage.isCategoryFocus(focus)) {
            category = focus;
            if (category == SettingsPage.CATEGORY_UPDATE) {
                /* 版本与更新分类的右侧内容就是更新子页，直接落到第一个可操作项「检查更新」。 */
                enterUpdate();
                return;
            }
            /* 通用与操作：OK 后右侧直接选中第一个可交互项。 */
            focus = SettingsPage.focusOfRow(0);
            view.invalidate();
            return;
        }
        int row = SettingsPage.rowOfFocus(focus);
        if (category == SettingsPage.CATEGORY_UPDATE) {
            enterUpdate();
            return;
        }
        switch (row) {
            case SettingsPage.HOME_ROW_SOUND:
                view.settingsToggleSound();
                break;
            case SettingsPage.HOME_ROW_KEY_DEBUG:
                view.settingsToggleKeyDebug();
                break;
            case SettingsPage.HOME_ROW_PHONE_DIR:
                view.settingsTogglePadStick();
                break;
            case SettingsPage.HOME_ROW_PHONE_PAD:
                view.settingsTogglePhonePad();
                break;
            default:
                break;
        }
        view.invalidate();
    }

    private void activateUpdate() {
        UpdateState state = center.state();
        switch (updateFocus) {
            case SettingsPage.FOCUS_BACK:
                screen = SettingsPage.SCREEN_HOME;
                focus = SettingsPage.CATEGORY_UPDATE;
                break;
            case SettingsPage.FOCUS_CHECK:
                if (state.phase == UpdatePhase.CHECKING) {
                    toast("正在检查更新…");
                } else if (!center.checkNow()) {
                    toast("上一次检查还没结束");
                }
                break;
            case SettingsPage.FOCUS_ACTION:
                activateAction(state);
                break;
            case SettingsPage.FOCUS_CHANNEL: {
                UpdateChannel next = center.channel().toggle();
                if (!center.setChannel(next)) {
                    toast(SettingsPage.TEXT_BETA_LOCKED);
                }
                break;
            }
            case SettingsPage.FOCUS_AUTO:
                center.setAutoCheck(!center.autoCheck());
                break;
            case SettingsPage.FOCUS_PROXY:
                view.settingsToggleAccelerator();
                toast("下载代理：" + view.settingsAcceleratorText());
                break;
            default:
                break;
        }
        view.invalidate();
    }

    private void activateAction(UpdateState state) {
        switch (state.phase) {
            case FOUND:
            case FAILED:
                if (!center.startDownload()) toast("下载未能启动，请稍后重试");
                break;
            case READY:
                installApk();
                break;
            case DOWNLOADING:
                toast("正在下载 " + state.percent() + "%，请稍候");
                break;
            default:
                break;
        }
    }

    private void installApk() {
        File apk = center.apkFile();
        if (apk == null) {
            toast("安装包不存在，请重新下载");
            return;
        }
        if (UpdateInstaller.needsPermission(context)) {
            toast(SettingsPage.TEXT_INSTALL_NEED_PERMISSION);
            UpdateInstaller.requestPermission(context);
            return;
        }
        if (!UpdateInstaller.install(context, apk)) toast("无法拉起安装界面");
    }

    /* ---------------- 绘制 ---------------- */

    public void draw(Canvas c) {
        c.drawColor(UiTokens.BACKGROUND);
        view.drawSettingsTopBar(c);
        if (screen == SettingsPage.SCREEN_HOME) drawHome(c);
        else drawUpdate(c);
        drawHint(c);
    }

    private void drawHint(Canvas c) {
        if (hint == null || hint.isEmpty()) return;
        if (SystemClock.uptimeMillis() > hintUntil) {
            hint = "";
            return;
        }
        text(c, hint, px(320f), px(HINT_Y), px(TEXT_SMALL), UiTokens.ACCENT, false);
    }

    private void drawHome(Canvas c) {
        text(c, SettingsPage.PAGE_HOME_TITLE, px(HOME_X), px(HOME_TITLE_Y), px(TEXT_TITLE),
                UiTokens.SPEC_TEXT_PRIMARY, true);
        text(c, SettingsPage.PAGE_HOME_SUB, px(HOME_X), px(HOME_SUB_Y),
                px(TEXT_SMALL), UiTokens.SPEC_TEXT_TERTIARY, false);
        line(c, px(HOME_X), px(HOME_LINE_Y), px(HOME_X + HOME_LINE_W), UiTokens.SPEC_BORDER_SUBTLE, px(2f));

        for (int i = 0; i < SettingsPage.CATEGORY_COUNT; i++) {
            drawNavItem(c, i);
        }
        /* 右栏列头：标明当前分类，双栏结构更明确。 */
        text(c, SettingsPage.categoryTitle(category()), px(ROW_X), px(ROW_HEAD_TITLE_Y), px(28f),
                UiTokens.PRIMARY, true);
        text(c, SettingsPage.categoryDesc(category()), px(ROW_X), px(ROW_HEAD_DESC_Y),
                px(TEXT_SMALL), UiTokens.SPEC_TEXT_TERTIARY, false);
        for (int row = 0; row < rowCount(); row++) {
            drawSettingRow(c, row);
        }
        text(c, SettingsPage.HOME_FOOT, px(FOOT_X), px(FOOT_Y), px(TEXT_SMALL),
                UiTokens.SPEC_TEXT_MUTED, false);
    }

    private float navItemTop(int index) {
        return NAV_Y + index * (NAV_ITEM_H + NAV_ITEM_GAP);
    }

    private void drawNavItem(Canvas c, int index) {
        boolean focused = focus == index;
        boolean current = category() == index;
        float top = navItemTop(index);
        rect(c, px(NAV_X), px(top), px(NAV_X + NAV_W), px(top + NAV_ITEM_H),
                focused ? UiTokens.SPEC_NAV_ACTIVE_FILL
                        : (current ? UiTokens.SURFACE : UiTokens.SPEC_SURFACE_ALT),
                UiTokens.SPEC_RADIUS_LG);
        if (focused) ring(c, px(NAV_X), px(top), px(NAV_X + NAV_W), px(top + NAV_ITEM_H),
                UiTokens.SPEC_RADIUS_LG);
        else strokeRect(c, px(NAV_X), px(top), px(NAV_X + NAV_W), px(top + NAV_ITEM_H),
                UiTokens.OUTLINE, UiTokens.SPEC_RADIUS_LG);
        int titleColor = current || focused ? UiTokens.PRIMARY : UiTokens.SPEC_TEXT_PRIMARY;
        text(c, SettingsPage.categoryTitle(index), px(NAV_X + NAV_TITLE_DX), px(top + NAV_TITLE_DY),
                px(30f), titleColor, true);
        text(c, SettingsPage.categoryDesc(index), px(NAV_X + NAV_TITLE_DX), px(top + NAV_DESC_DY),
                px(TEXT_DESC), UiTokens.SPEC_TEXT_SECONDARY, false);
    }

    private float rowTop(int row) {
        return ROW_Y + row * (ROW_H + ROW_GAP);
    }

    private void drawSettingRow(Canvas c, int row) {
        boolean focused = focus == SettingsPage.focusOfRow(row);
        float top = rowTop(row);
        rect(c, px(ROW_X), px(top), px(ROW_X + ROW_W), px(top + ROW_H),
                focused ? UiTokens.SPEC_ELEVATED : UiTokens.SURFACE, UiTokens.SPEC_RADIUS_LG);
        if (focused) {
            ring(c, px(ROW_X), px(top), px(ROW_X + ROW_W), px(top + ROW_H), UiTokens.SPEC_RADIUS_LG);
        } else {
            strokeRect(c, px(ROW_X), px(top), px(ROW_X + ROW_W), px(top + ROW_H),
                    UiTokens.OUTLINE, UiTokens.SPEC_RADIUS_LG);
        }
        if (category() == SettingsPage.CATEGORY_UPDATE) {
            /* 版本与更新分类下右栏唯一入口，OK 进入更新子页。 */
            text(c, SettingsPage.CATEGORY_UPDATE_TITLE, px(ROW_X + ROW_TITLE_DX), px(top + ROW_TITLE_DY),
                    px(TEXT_ROW), UiTokens.SPEC_TEXT_PRIMARY, true);
            text(c, SettingsPage.CATEGORY_UPDATE_DESC, px(ROW_X + ROW_TITLE_DX), px(top + ROW_DESC_DY),
                    px(TEXT_DESC), UiTokens.SPEC_TEXT_SECONDARY, false);
            textRight(c, "v" + BuildConfig.VERSION_NAME, px(ROW_VALUE_RIGHT), px(top + ROW_DESC_DY),
                    px(TEXT_VALUE), focused ? UiTokens.PRIMARY : UiTokens.SPEC_TEXT_SECONDARY, true);
            text(c, "›", px(ROW_CHEVRON_X), px(top + ROW_DESC_DY), px(28f),
                    UiTokens.SPEC_TEXT_MUTED, false);
            return;
        }
        text(c, SettingsPage.title(row), px(ROW_X + ROW_TITLE_DX), px(top + ROW_TITLE_DY),
                px(TEXT_ROW), UiTokens.SPEC_TEXT_PRIMARY, true);
        text(c, SettingsPage.desc(row), px(ROW_X + ROW_TITLE_DX), px(top + ROW_DESC_DY),
                px(TEXT_DESC), UiTokens.SPEC_TEXT_SECONDARY, false);

        String value = SettingsPage.homeValue(row, view.settingsSoundOn(), view.settingsKeyDebugOn(),
                view.settingsPadStick(), view.settingsPhonePadOn(), view.settingsPhonePadStatus());
        textRight(c, value, px(ROW_VALUE_RIGHT), px(top + ROW_DESC_DY), px(TEXT_VALUE),
                focused ? UiTokens.PRIMARY : UiTokens.SPEC_TEXT_SECONDARY, true);
        text(c, "›", px(ROW_CHEVRON_X), px(top + ROW_DESC_DY), px(28f),
                UiTokens.SPEC_TEXT_MUTED, false);
    }

    private void drawUpdate(Canvas c) {
        text(c, SettingsPage.BREADCRUMB, px(UPD_X), px(UPD_BREAD_Y), px(TEXT_SMALL),
                UiTokens.SPEC_TEXT_TERTIARY, false);
        text(c, SettingsPage.PAGE_UPDATE_TITLE, px(UPD_X), px(UPD_TITLE_Y), px(TEXT_TITLE),
                UiTokens.SPEC_TEXT_PRIMARY, true);
        text(c, SettingsPage.PAGE_UPDATE_SUB, px(UPD_X), px(UPD_SUB_Y),
                px(TEXT_SMALL), UiTokens.SPEC_TEXT_TERTIARY, false);
        line(c, px(UPD_X), px(UPD_LINE_Y), px(UPD_X + UPD_LINE_W), UiTokens.SPEC_BORDER_SUBTLE, px(2f));

        drawUpdateLeftNav(c);
        drawCurrentVersionCard(c);
        UpdateState state = center.state();
        if (SettingsPage.showsRelease(state)) drawReleaseCard(c, state);
        drawUpdateSettingsCard(c);
    }

    private float card2Top() {
        return CARD1_Y + CARD1_H + CARD2_GAP;
    }

    /* 只有拿到可展示的更新说明时才算「有说明」，空列表等同于没有说明。 */
    private boolean card2HasNotes(UpdateState state) {
        return state != null && state.release != null
                && state.release.notes != null && !state.release.notes.isEmpty();
    }

    /* 没有更新说明时卡片压到紧凑高度，说明区整块不占位。 */
    private float card2Height(UpdateState state) {
        if (!card2HasNotes(state)) return REL_H_COMPACT;
        int count = Math.min(state.release.notes.size(), ReleaseInfo.MAX_NOTES);
        return REL_NOTE_DY + count * REL_NOTE_STEP + 40f;
    }

    /* 更新设置卡片紧贴上一张卡片，卡片被隐藏时不留空档。 */
    private float card3Top(UpdateState state) {
        if (!SettingsPage.showsRelease(state)) return card2Top();
        return card2Top() + card2Height(state) + CARD3_GAP;
    }

    private void drawUpdateLeftNav(Canvas c) {
        text(c, SettingsPage.CATEGORY_GENERAL_TITLE, px(UPD_LEFT), px(UPD_BACK_LABEL_Y), px(28f),
                UiTokens.SPEC_TEXT_TERTIARY, false);
        rect(c, px(UPD_PILL_X), px(UPD_PILL_Y), px(UPD_PILL_X + UPD_PILL_W),
                px(UPD_PILL_Y + UPD_PILL_H), UiTokens.PRIMARY, UiTokens.SPEC_RADIUS_SM);
        if (updateFocus == SettingsPage.FOCUS_BACK) {
            ring(c, px(UPD_PILL_X), px(UPD_PILL_Y), px(UPD_PILL_X + UPD_PILL_W),
                    px(UPD_PILL_Y + UPD_PILL_H), UiTokens.SPEC_RADIUS_SM);
        }
        text(c, SettingsPage.CATEGORY_UPDATE_TITLE, px(UPD_LEFT), px(UPD_ACTIVE_TEXT_Y), px(28f),
                UiTokens.SPEC_TEXT_PRIMARY, true);
    }

    private void card(Canvas c, float top, float height) {
        rect(c, px(UPD_X), px(top), px(CARD_RIGHT), px(top + height), UiTokens.SURFACE,
                UiTokens.SPEC_RADIUS_LG);
        strokeRect(c, px(UPD_X), px(top), px(CARD_RIGHT), px(top + height), UiTokens.OUTLINE,
                UiTokens.SPEC_RADIUS_LG);
    }

    private void drawCurrentVersionCard(Canvas c) {
        card(c, CARD1_Y, CARD1_H);
        rect(c, px(ICON_X), px(ICON_Y), px(ICON_X + ICON_SIZE), px(ICON_Y + ICON_SIZE),
                UiTokens.PRIMARY, UiTokens.SPEC_RADIUS_LG);
        textCenter(c, "v", px(ICON_X + ICON_SIZE / 2f), px(ICON_Y + 24f),
                px(28f), UiTokens.SPEC_TEXT_PRIMARY, true);
        text(c, "当前版本", px(VER_TEXT_X), px(VER_TITLE_Y), px(TEXT_DESC),
                UiTokens.SPEC_TEXT_TERTIARY, false);
        text(c, localVersionText(), px(VER_TEXT_X), px(VER_VALUE_Y), px(TEXT_ROW),
                UiTokens.SPEC_TEXT_PRIMARY, true);
        UpdateState state = center.state();
        text(c, SettingsPage.statusLine(state, center.lastCheckText()), px(VER_TEXT_X),
                px(VER_STATUS_Y), px(TEXT_SMALL), statusColor(state), false);

        boolean focused = updateFocus == SettingsPage.FOCUS_CHECK;
        rect(c, px(CHECK_X), px(CHECK_Y), px(CHECK_X + CHECK_W), px(CHECK_Y + CHECK_H),
                focused ? UiTokens.SPEC_ELEVATED : UiTokens.SURFACE, UiTokens.SPEC_RADIUS_LG);
        strokeRect(c, px(CHECK_X), px(CHECK_Y), px(CHECK_X + CHECK_W), px(CHECK_Y + CHECK_H),
                focused ? UiTokens.PRIMARY : UiTokens.OUTLINE, UiTokens.SPEC_RADIUS_LG);
        textCenter(c, SettingsPage.checkButtonText(state), px(CHECK_X + CHECK_W / 2f),
                px(CHECK_Y + 32f), px(TEXT_BTN),
                focused ? UiTokens.SPEC_TEXT_PRIMARY : UiTokens.SPEC_TEXT_SECONDARY, true);
    }

    private String localVersionText() {
        return "v" + BuildConfig.VERSION_NAME + "  ·  Build " + BuildConfig.VERSION_CODE;
    }

    private int statusColor(UpdateState state) {
        switch (state.phase) {
            case LATEST:
            case READY:
                return UiTokens.SUCCESS;
            case FOUND:
                return UiTokens.ACCENT;
            case DOWNLOADING:
            case CHECKING:
                return UiTokens.PRIMARY;
            case FAILED:
                return UiTokens.ERROR;
            default:
                return UiTokens.SPEC_TEXT_TERTIARY;
        }
    }

    private void drawReleaseCard(Canvas c, UpdateState state) {
        float cardTop = card2Top();
        boolean hasNotes = card2HasNotes(state);
        float cardHeight = card2Height(state);
        /* 说明为空时卡片高度直接收缩，说明区隐藏，infoY 贴着卡片底部，不留空白。 */
        float infoY = cardTop + cardHeight - 46f;
        card(c, cardTop, cardHeight);
        int labelColor = state.phase == UpdatePhase.FAILED ? UiTokens.ERROR
                : (state.phase == UpdatePhase.READY ? UiTokens.SUCCESS : UiTokens.PRIMARY);
        text(c, SettingsPage.releaseLabel(state), px(CARD2_TEXT_X), px((cardTop + REL_LABEL_DY)),
                px(TEXT_DESC), labelColor, true);
        text(c, state.versionLabel(), px(CARD2_TEXT_X), px(cardTop + REL_TITLE_DY), px(TEXT_ROW),
                UiTokens.SPEC_TEXT_PRIMARY, true);

        String meta;
        if (state.phase == UpdatePhase.DOWNLOADING) {
            meta = state.progressText() + "  ·  " + state.remainingText();
        } else {
            meta = state.sizeText() + "  ·  " + state.publishedText() + "  ·  "
                    + state.diffText(BuildConfig.VERSION_NAME);
        }
        text(c, meta, px(CARD2_TEXT_X), px(cardTop + REL_META_DY), px(TEXT_SMALL),
                UiTokens.SPEC_TEXT_TERTIARY, false);

        if (hasNotes) {
            int line = 0;
            for (String note : state.release.notes) {
                text(c, "·  " + note, px(CARD2_TEXT_X), px(cardTop + REL_NOTE_DY + line * REL_NOTE_STEP),
                        px(TEXT_DESC), UiTokens.SPEC_TEXT_SECONDARY, false);
                line++;
                if (line >= ReleaseInfo.MAX_NOTES) break;
            }
        }

        if (state.phase == UpdatePhase.DOWNLOADING) {
            float barW = 1120f;
            rect(c, px(CARD2_TEXT_X), px(infoY), px(CARD2_TEXT_X + barW),
                    px(infoY + 16f), UiTokens.SPEC_ELEVATED, 8f);
            float fill = Math.max(0f, Math.min(1f, state.percent() / 100f));
            if (fill > 0f) {
                rect(c, px(CARD2_TEXT_X), px(infoY),
                        px(CARD2_TEXT_X + barW * fill), px(infoY + 16f),
                        UiTokens.PRIMARY, 8f);
            }
        } else {
            text(c, "安装包大小 " + UpdateState.formatBytes(releaseSize(state))
                    + "  ·  签名校验 通过", px(CARD2_TEXT_X), px(infoY),
                    px(TEXT_SMALL), UiTokens.SPEC_TEXT_MUTED, false);
        }

        line(c, px(ACTION_DIV_X), px(cardTop + 24f), px(ACTION_DIV_X),
                UiTokens.OUTLINE, px(2f), px(cardTop + cardHeight - 24f));

        boolean focused = updateFocus == SettingsPage.FOCUS_ACTION;
        boolean enabled = SettingsPage.actionEnabled(state);
        rect(c, px(ACTION_X), px((cardTop + ACTION_DY)), px(ACTION_X + ACTION_W), px((cardTop + ACTION_DY) + ACTION_H),
                enabled ? UiTokens.PRIMARY : UiTokens.SPEC_ELEVATED, UiTokens.SPEC_RADIUS_LG);
        if (focused) {
            ring(c, px(ACTION_X), px((cardTop + ACTION_DY)), px(ACTION_X + ACTION_W),
                    px((cardTop + ACTION_DY) + ACTION_H), UiTokens.SPEC_RADIUS_LG);
        }
        textCenter(c, SettingsPage.actionText(state), px(ACTION_X + ACTION_W / 2f),
                px(cardTop + ACTION_DY + 34f), px(TEXT_BTN),
                enabled ? UiTokens.SPEC_TEXT_PRIMARY : UiTokens.SPEC_TEXT_TERTIARY, true);
    }

    private long releaseSize(UpdateState state) {
        if (state.totalBytes > 0L) return state.totalBytes;
        return state.release == null ? 0L : state.release.apkSize;
    }

    private void drawUpdateSettingsCard(Canvas c) {
        float cardTop = card3Top(center.state());
        card(c, cardTop, CARD3_H);
        text(c, SettingsPage.TEXT_CHANNEL_TITLE, px(CARD2_TEXT_X), px(cardTop + CH_TITLE_DY),
                px(28f), UiTokens.SPEC_TEXT_PRIMARY, true);

        boolean channelFocused = updateFocus == SettingsPage.FOCUS_CHANNEL;
        rect(c, px(SEG_X), px(cardTop + SEG_DY), px(SEG_X + SEG_W), px(cardTop + SEG_DY + SEG_H), UiTokens.BACKGROUND,
                UiTokens.SPEC_RADIUS_PILL);
        strokeRect(c, px(SEG_X), px(cardTop + SEG_DY), px(SEG_X + SEG_W), px(cardTop + SEG_DY + SEG_H),
                channelFocused ? UiTokens.PRIMARY : UiTokens.OUTLINE, UiTokens.SPEC_RADIUS_PILL);

        UpdateChannel channel = center.channel();
        boolean stable = channel == UpdateChannel.STABLE;
        float activeX = stable ? SEG_X + 5f : SEG_X + 5f + SEG_ACTIVE_W;
        rect(c, px(activeX), px(cardTop + SEG_DY + 5f), px(activeX + SEG_ACTIVE_W), px(cardTop + SEG_DY + SEG_H - 5f),
                UiTokens.PRIMARY, UiTokens.SPEC_RADIUS_PILL);
        /* Beta 阶段不可选：文字压暗并给「暂未开放」，不隐藏（设计稿两个选项都画了）。 */
        text(c, UpdateChannel.OPTION_STABLE, px(SEG_X + 22f), px(cardTop + SEG_DY + 37f),
                px(TEXT_DESC), stable ? UiTokens.SPEC_TEXT_PRIMARY
                        : UiTokens.SPEC_TEXT_MUTED, stable);
        text(c, UpdateChannel.OPTION_BETA, px(SEG_X + SEG_ACTIVE_W + 22f), px(cardTop + SEG_DY + 37f),
                px(TEXT_DESC), !stable ? UiTokens.SPEC_TEXT_PRIMARY
                        : UiTokens.SPEC_TEXT_MUTED, !stable);
        String note = SettingsPage.channelNote(UpdateChannel.BETA);
        text(c, SettingsPage.TEXT_CHANNEL_HINT + (note.isEmpty() ? "" : "  ·  Beta " + note),
                px(SEG_X), px(cardTop + CH_HINT_DY), px(TEXT_SMALL), UiTokens.SPEC_TEXT_MUTED, false);

        line(c, px(1032f), px(cardTop + 28f), px(1032f), UiTokens.OUTLINE, px(2f),
                px(cardTop + CARD3_H - 28f));

        text(c, SettingsPage.TEXT_AUTO_TITLE, px(AUTO_X), px(cardTop + AUTO_TITLE_DY), px(28f),
                UiTokens.SPEC_TEXT_PRIMARY, true);
        text(c, SettingsPage.TEXT_AUTO_HINT, px(AUTO_X), px(cardTop + AUTO_HINT_DY),
                px(TEXT_SMALL), UiTokens.SPEC_TEXT_MUTED, false);

        boolean auto = center.autoCheck();
        rect(c, px(TOGGLE_X), px(cardTop + TOGGLE_DY), px(TOGGLE_X + TOGGLE_W), px(cardTop + TOGGLE_DY + TOGGLE_H),
                auto ? UiTokens.PRIMARY : UiTokens.SPEC_ELEVATED, UiTokens.SPEC_RADIUS_PILL);
        float knobX = auto ? TOGGLE_X + TOGGLE_W - 5f - 36f : TOGGLE_X + 5f;
        rect(c, px(knobX), px(cardTop + TOGGLE_DY + 5f), px(knobX + 36f), px(cardTop + TOGGLE_DY + TOGGLE_H - 5f),
                auto ? UiTokens.SPEC_TEXT_PRIMARY : UiTokens.SPEC_TEXT_TERTIARY,
                UiTokens.SPEC_RADIUS_PILL);
        if (updateFocus == SettingsPage.FOCUS_AUTO) {
            ring(c, px(TOGGLE_X - 8f), px(cardTop + TOGGLE_DY - 8f), px(TOGGLE_X + TOGGLE_W + 8f),
                    px(cardTop + TOGGLE_DY + TOGGLE_H + 8f), UiTokens.SPEC_RADIUS_PILL);
        }

        line(c, px(AUTO_X), px(cardTop + AUTO_DIV_DY), px(CARD_RIGHT - 40f), UiTokens.OUTLINE, px(2f),
                px(cardTop + AUTO_DIV_DY));
        text(c, SettingsPage.TEXT_PROXY_TITLE, px(AUTO_X), px(cardTop + PROXY_TITLE_DY),
                px(28f), UiTokens.SPEC_TEXT_PRIMARY, true);
        textRight(c, view.settingsAcceleratorText(), px(PROXY_VALUE_RIGHT), px(cardTop + PROXY_TITLE_DY),
                px(TEXT_VALUE), UiTokens.SPEC_TEXT_SECONDARY, false);
        text(c, "›", px(PROXY_CHEVRON_X), px(cardTop + PROXY_TITLE_DY), px(28f),
                UiTokens.SPEC_TEXT_MUTED, false);
        if (updateFocus == SettingsPage.FOCUS_PROXY) {
            ring(c, px(AUTO_X - 16f), px(cardTop + AUTO_DIV_DY + 4f), px(CARD_RIGHT - 20f), px(cardTop + CARD3_H - 8f),
                    UiTokens.SPEC_RADIUS_MD);
        }
    }

    /** 首页右侧行所属分类：设计稿只有「通用与操作」带可操作的行，固定为 0。 */
    private int category() {
        return category;
    }

    /* ---------------- 基础绘制 ---------------- */

    private static float px(float design) {
        return design * UiTokens.BOARD_TO_DESIGN;
    }

    private void paintFill(int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        paint.setStrokeWidth(0f);
        paint.setTypeface(Typeface.DEFAULT);
    }

    private void rect(Canvas c, float l, float t, float r, float b, int color, float radius) {
        paintFill(color);
        c.drawRoundRect(l, t, r, b, radius, radius, paint);
    }

    private void strokeRect(Canvas c, float l, float t, float r, float b, int color, float radius) {
        paint.setStyle(Paint.Style.STROKE);
        
        paint.setStrokeWidth(Math.max(1f, px(2f)));
        paint.setColor(color);
        c.drawRoundRect(l, t, r, b, radius, radius, paint);
    }

    private void ring(Canvas c, float l, float t, float r, float b, float radius) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(UiTokens.SPEC_FOCUS_STROKE);
        paint.setColor(UiTokens.PRIMARY);
        c.drawRoundRect(l, t, r, b, radius, radius, paint);
    }

    private void line(Canvas c, float x1, float y1, float x2, int color, float width) {
        line(c, x1, y1, x2, color, width, y1);
    }

    private void line(Canvas c, float x1, float y1, float x2, int color, float width, float y2) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, width));
        paint.setColor(color);
        c.drawLine(x1, y1, x2, y2, paint);
    }

    private void text(Canvas c, String value, float left, float top, float size, int color,
            boolean bold) {
        if (value == null || value.isEmpty()) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        paint.setTextSize(size);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        Paint.FontMetrics fm = paint.getFontMetrics();
        c.drawText(value, left, top - fm.ascent, paint);
    }

    private void textRight(Canvas c, String value, float right, float top, float size, int color,
            boolean bold) {
        if (value == null || value.isEmpty()) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        paint.setTextSize(size);
        paint.setTextAlign(Paint.Align.RIGHT);
        paint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        Paint.FontMetrics fm = paint.getFontMetrics();
        c.drawText(value, right, top - fm.ascent, paint);
    }

    private void textCenter(Canvas c, String value, float centerX, float top, float size, int color,
            boolean bold) {
        if (value == null || value.isEmpty()) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        paint.setTextSize(size);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        Paint.FontMetrics fm = paint.getFontMetrics();
        c.drawText(value, centerX, top - fm.ascent, paint);
    }
}

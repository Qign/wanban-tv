package tv.wanban.core.ui;
import tv.wanban.core.hall.ArcadeView;

/**
 * v0.3.0：界面重构的唯一定量常量源（design tokens）。
 *
 * <p>规格唯一来源：{@code Pages/UI-v4设计规范.md} 的「B 设计基础 v4」，所有尺寸以
 * 1920×1080 画板 px 为准。本类只放数值与换算，不含任何绘制逻辑，也暂不被任何既有
 * 调用点引用——逐块改造时从这里取值，改一处即全站生效，避免颜色/字号/圆角散落在
 * 各个 draw 方法里各写一套。
 *
 * <p>三套单位的关系（规范 §B 一句话边界：dp = 画板 px ÷ 2）：
 * <ul>
 *   <li>画板 px：设计稿上的原始数值，本类注释与换算因子全部按这个口径标注；</li>
 *   <li>设计空间单位：{@link ArcadeView} 的 Canvas 固定按 1280×720 绘制，
 *       因此对外暴露的 {@code float} 常量都已经乘上 {@link #BOARD_TO_DESIGN}（= 2/3），
 *       拿到就能直接喂给 {@code Paint.setTextSize} / {@code drawRoundRect}；</li>
 *   <li>dp：Android 控件（XML、View 布局）口径，1dp = 2 画板 px。</li>
 * </ul>
 *
 * <p>聚焦态按规范「3px 主色描边 + 背景提亮 + 上浮 3px，140ms ease-out，不做缩放」逐项落地：
 * 描边宽度取 {@link #FOCUS_STROKE}，背景提亮取 {@link #FOCUS_SURFACE}，上浮取
 * {@link #FOCUS_LIFT}，时长取 {@link #FOCUS_ANIM_MS}，缓动曲线取四个控制点，
 * 缩放恒为 {@link #FOCUS_SCALE}（1f，即禁止缩放）。
 */
public final class UiTokens {
    public UiTokens() { }

    /* ---------- 画板与单位换算 ---------- */

    /** 设计画板宽度（1920×1080，规范 §B 的基准画板）。 */
    public static final float BOARD_W = 1920f;
    /** 设计画板高度。 */
    public static final float BOARD_H = 1080f;

    /** 渲染设计空间宽度：{@link ArcadeView} 的 Canvas 坐标上限。 */
    public static final float DESIGN_W = 1280f;
    /** 渲染设计空间高度。 */
    public static final float DESIGN_H = 720f;

    /** 画板 px → 设计空间单位的换算系数（1280 / 1920 = 2/3）。 */
    public static final float BOARD_TO_DESIGN = DESIGN_W / BOARD_W;
    /** 画板 px → dp 的换算系数（规范 §B：dp = 画板 px ÷ 2）。 */
    public static final float BOARD_TO_DP = 0.5f;

    /** 画板 px 直接换算成设计空间单位，便于照设计稿原值书写。 */
    public static float fromBoard(float boardPx) {
        return boardPx * BOARD_TO_DESIGN;
    }

    /* ---------- 色彩 token（规范 §B 3.1） ---------- */

    /** 画面底色 #0A0C11。 */
    public static final int BACKGROUND = 0xFF0A0C11;
    /** 卡片背景 #161A23。 */
    public static final int SURFACE = 0xFF161A23;
    /** 悬浮 / 弹层背景 #1F2531。 */
    public static final int SURFACE_ELEVATED = 0xFF1F2531;
    /** 边框 / 分割线 #2C3341。 */
    public static final int OUTLINE = 0xFF2C3341;
    /** 主色 / 焦点 / 主按钮 #6E7CFF。 */
    public static final int PRIMARY = 0xFF6E7CFF;
    /** 精选 / HOT / 徽章 #FFC46B。 */
    public static final int ACCENT = 0xFFFFC46B;
    /** 就绪 / 已安装 #4ADE9B。 */
    public static final int SUCCESS = 0xFF4ADE9B;
    /** 失败 / 危险 #FF7A7A。 */
    public static final int ERROR = 0xFFFF7A7A;

    /* ---------- 五级 Type Scale（规范 §B 3.2） ---------- */

    /** Display：页面大标题，34sp / 画板 68px。 */
    public static final float TYPE_DISPLAY = 68f * BOARD_TO_DESIGN;
    /** Title：分区标题，22sp / 画板 44px。 */
    public static final float TYPE_TITLE = 44f * BOARD_TO_DESIGN;
    /** Subtitle：卡片游戏名，24sp / 画板 48px。 */
    public static final float TYPE_SUBTITLE = 48f * BOARD_TO_DESIGN;
    /** Body：说明文 / 标签 / 状态，18sp / 画板 36px。 */
    public static final float TYPE_BODY = 36f * BOARD_TO_DESIGN;
    /** Caption：版本号 / 版权，16sp / 画板 32px（下限，不可再低）。 */
    public static final float TYPE_CAPTION = 32f * BOARD_TO_DESIGN;

    /** 同一套 Type Scale 的 sp 值，供 XML / 系统控件使用。 */
    public static final int SP_DISPLAY = 34;
    /** 见 {@link #SP_DISPLAY}。 */
    public static final int SP_TITLE = 22;
    /** 见 {@link #SP_DISPLAY}。 */
    public static final int SP_SUBTITLE = 24;
    /** 见 {@link #SP_DISPLAY}。 */
    public static final int SP_BODY = 18;
    /** 见 {@link #SP_DISPLAY}。 */
    public static final int SP_CAPTION = 16;

    /* ---------- 基础单位、边距与间隙（规范 §B 3.3） ---------- */

    /** 基础单位 4px：所有间距的第一性网格，其他间距应为其整数倍。 */
    public static final float UNIT = 4f * BOARD_TO_DESIGN;
    /** 页面安全边距 84px：内容区四边不得越过这条线。 */
    public static final float PAGE_MARGIN = 84f * BOARD_TO_DESIGN;
    /** 卡片间距 24px。 */
    public static final float CARD_GAP = 24f * BOARD_TO_DESIGN;

    /* ---------- 圆角（规范 §B 3.3） ---------- */

    /** 卡片圆角 18px。 */
    public static final float RADIUS_CARD = 18f * BOARD_TO_DESIGN;
    /** 弹层圆角 24px。 */
    public static final float RADIUS_SHEET = 24f * BOARD_TO_DESIGN;

    /* ---------- 聚焦态（规范 §B 3.3） ---------- */

    /** 焦点描边宽度 3px，颜色用 {@link #PRIMARY}。 */
    public static final float FOCUS_STROKE = 3f * BOARD_TO_DESIGN;
    /**
     * 焦点背景提亮目标色：规范只写「背景提亮」未给叠色值，这里取 token 内最接近的
     * 悬浮层色 {@link #SURFACE_ELEVATED}，保证同一套色彩的提亮只有一种结果。
     */
    public static final int FOCUS_SURFACE = SURFACE_ELEVATED;

    /**
     * v0.2.6.7（B）：顶部 tab 焦点框 —— 填充要比 {@link #SURFACE_ELEVATED} 更亮，
     * 再叠一层 {@link #PRIMARY} 描边，保证在 {@code TOPBAR_BG(#0D1017)} 上一眼可辨。
     */
    public static final int TOPBAR_TAB_FOCUS_FILL = 0xFF2A3345;
    /** tab 焦点框描边宽度：与规范焦点描边同源，避免两套粗细。 */
    public static final float TOPBAR_TAB_FOCUS_STROKE = FOCUS_STROKE;
    /** 焦点上浮距离 3px（向上为负偏移，绘制时减去本值）。 */
    public static final float FOCUS_LIFT = 3f * BOARD_TO_DESIGN;
    /** 焦点动画时长 140ms。 */
    public static final long FOCUS_ANIM_MS = 140L;
    /** ease-out 缓动曲线 cubic-bezier(0, 0, 0.58, 1) 的四控制点。 */
    public static final float FOCUS_EASE_X1 = 0f;
    /** 见 {@link #FOCUS_EASE_X1}。 */
    public static final float FOCUS_EASE_Y1 = 0f;
    /** 见 {@link #FOCUS_EASE_X1}。 */
    public static final float FOCUS_EASE_X2 = 0.58f;
    /** 见 {@link #FOCUS_EASE_X1}。 */
    public static final float FOCUS_EASE_Y2 = 1f;
    /** 规范明确「不做缩放」，焦点态缩放恒为 1f。 */
    public static final float FOCUS_SCALE = 1f;

    /* ---------- 导航与内容区（规范 §B 3.3） ---------- */

    /** 左侧导航栏宽度 104px。 */
    public static final float NAV_RAIL_W = 104f * BOARD_TO_DESIGN;
    /** 内容区左内边距 84px（与页面安全边距同值，语义上仍单列一项）。 */
    public static final float CONTENT_PAD_LEFT = 84f * BOARD_TO_DESIGN;

    /* ---------- 文本色：规范 §3.1 只定义了 8 个色彩 token，未单列文本色 ---------- */
    /* 这里按「Surface 提亮到可读亮度」推导三级文本色，只由本文件定义， */
    /* 设计侧后续若给出正式文本色，改这三行即可全局生效。 */

    /** 大标题 / 卡片游戏名。 */
    public static final int TEXT_PRIMARY = 0xFFE8EBF2;
    /** 说明文 / 卡片副标题 / 状态值。 */
    public static final int TEXT_SECONDARY = 0xFFA8B0C2;
    /** 未选中项 / 版本号 / 次要注释。 */
    public static final int TEXT_MUTED = 0xFF6B7488;

    /* ---------- 由规范值派生的布局，避免各绘制类各算一套 ---------- */

    /** 内容区左边线 = 导航栏宽 + 内容区左内边距。 */
    /* v4：左侧竖排导航取消，内容左线直接取设计稿的 128px 画板边距（= 64dp）。 */
    public static final float CONTENT_LEFT = 128f * BOARD_TO_DESIGN;
    /** 内容区右边线 = 画板宽 - 页面安全边距。 */
    public static final float CONTENT_RIGHT = DESIGN_W - PAGE_MARGIN;
    /** 内容区宽度。 */
    public static final float CONTENT_W = CONTENT_RIGHT - CONTENT_LEFT;
    /** 内容区顶边线：大标题下方留白后的第一行内容。 */
    public static final float CONTENT_TOP = 170f;
    /** 内容区底边线：上方留出底部提示栏。 */
    public static final float CONTENT_BOTTOM = 640f;
    /** 两列卡片时的单卡宽度 = (内容宽 - 卡片间距) / 2。 */
    public static final float CARD_COL_W = (CONTENT_W - CARD_GAP) / 2f;
    /* ---------- 左侧 rail（v4 设计稿实测：104 宽，单项 72×76，圆角 14，步长 88） ---------- */

    /** rail 整体底色 #0D1017（v4 设计稿新增 token，整列通到底）。 */
    public static final int RAIL_BG = 0xFF0D1017;
    /** 未选中导航项文字色 #939EB2（v4 设计稿「次要字」）。 */
    public static final int RAIL_ITEM_TEXT = 0xFF939EB2;
    /** 选中导航项文字色：选中态是主色实心块，文字用白色。 */
    public static final int RAIL_ITEM_TEXT_ON = 0xFFFFFFFF;

    /** 导航栏内单项左边线 16px（v4 设计稿 navActive.navGames 均从 x=16 起）。 */
    public static final float RAIL_X = 16f * BOARD_TO_DESIGN;
    /** 导航栏内单项宽度 72px（v4 设计稿）。 */
    public static final float RAIL_ITEM_W = 72f * BOARD_TO_DESIGN;
    /** 导航栏内单项高度 76px（v4 设计稿，用户反馈「高度调高」的权威值）。 */
    public static final float RAIL_ITEM_H = 76f * BOARD_TO_DESIGN;
    /** 导航栏首个单项的顶边 y=108（v4 设计稿 navActive.y）。 */
    public static final float RAIL_TOP = 108f * BOARD_TO_DESIGN;
    /** 导航栏单项之间的竖向间隔 12px（步长 = 76 + 12 = 88）。 */
    public static final float RAIL_ITEM_GAP = 12f * BOARD_TO_DESIGN;
    /** 导航项圆角 14px（v4 设计稿）。 */
    public static final float RAIL_RADIUS = 14f * BOARD_TO_DESIGN;

    /** 选中项左侧激活竖条：x=0、y=118、3×56、圆角 3（v4 设计稿）。 */
    public static final float RAIL_ACTIVE_BAR_X = 0f;
    /** 见 {@link #RAIL_ACTIVE_BAR_X}。 */
    public static final float RAIL_ACTIVE_BAR_Y = 118f * BOARD_TO_DESIGN;
    /** 见 {@link #RAIL_ACTIVE_BAR_X}。 */
    public static final float RAIL_ACTIVE_BAR_W = 3f * BOARD_TO_DESIGN;
    /** 见 {@link #RAIL_ACTIVE_BAR_X}。 */
    public static final float RAIL_ACTIVE_BAR_H = 56f * BOARD_TO_DESIGN;

    /** rail 顶部 logo 方块：x=30、y=34、44×44、圆角 12、主色填充 + 白色「玩」（v4 设计稿）。 */
    public static final float RAIL_LOGO_X = 30f * BOARD_TO_DESIGN;
    /** 见 {@link #RAIL_LOGO_X}。 */
    public static final float RAIL_LOGO_Y = 34f * BOARD_TO_DESIGN;
    /** 见 {@link #RAIL_LOGO_X}。 */
    public static final float RAIL_LOGO_SIZE = 44f * BOARD_TO_DESIGN;
    /** 见 {@link #RAIL_LOGO_X}。 */
    public static final float RAIL_LOGO_RADIUS = 12f * BOARD_TO_DESIGN;
    /** logo 内「玩」的字号 22px。 */
    public static final float RAIL_LOGO_TEXT = 22f * BOARD_TO_DESIGN;
    /** 滚动条宽度与距内容区右边线的间距。 */
    public static final float SCROLLBAR_W = 8f;

    /** 轨道/分隔线：主描边色 OUTLINE 的 20% 透明版本，用于滚动条轨道等弱化元素。 */
    public static final int OUTLINE_SOFT = 0x332C3341;
    /** v0.3.0：错误色 44% 透明度，用于爆炸消散环等软特效。 */
    public static final int ERROR_SOFT = 0x70FF7A7A;

    /** 弹层遮罩：背景色 80% 不透明，压暗但不发灰。 */
    public static final int SCRIM = 0xCC0A0C11;

    /* ---------- 虚拟按键（I 板：手机摇杆版/方向键版 + 电视三键共用） ---------- */
    /** 常态底色：SURFACE 30% 悬浮，透出游戏画面又不糊住。 */
    public static final int PAD_FILL = 0x4D1F2531;
    /** 降级态底色：暂停/半透明时进一步压暗。 */
    public static final int PAD_FILL_DIM = 0x331F2531;
    /** 按下/聚焦底色：PRIMARY 60% 提亮。 */
    public static final int PAD_FILL_ON = 0x996E7CFF;
    /** 摇杆拇指常态底色。 */
    public static final int PAD_FILL_SOFT = 0x8D2C3341;
    /** 按键描边：OUTLINE 60%。 */
    public static final int PAD_EDGE = 0x992C3341;

    /* ---------- 顶部横向导航栏（v4 · 88px 画板高，替换左侧 104px 竖排 rail） ---------- */
    /** 顶栏高度：88px 画板 = 58.67 设计 px（44dp）。 */
    public static final float TOPBAR_H = 88f * BOARD_TO_DESIGN;
    /** 顶栏底部分隔线厚度。 */
    public static final float TOPBAR_LINE_H = 1f;
    /** 顶栏底色 #0D1017，比背景略亮一档。 */
    public static final int TOPBAR_BG = 0xFF0D1017;
    /** 顶栏底部分隔线 #1A1F29。 */
    public static final int TOPBAR_LINE = 0xFF1A1F29;
    /** logo 方块：(32,22) 44×44，圆角 12。 */
    public static final float TOPBAR_LOGO_X = 32f * BOARD_TO_DESIGN;
    public static final float TOPBAR_LOGO_Y = 22f * BOARD_TO_DESIGN;
    public static final float TOPBAR_LOGO_SIZE = 44f * BOARD_TO_DESIGN;
    public static final float TOPBAR_LOGO_RADIUS = 12f * BOARD_TO_DESIGN;
    public static final float TOPBAR_LOGO_TEXT = 22f * BOARD_TO_DESIGN;
    /** 品牌名「玩伴 TV」左线 x=88。 */
    /* v0.2.6.4（1220 反馈 3）：左侧 logo 方块去掉，品牌字直接贴左边距 32。 */
    public static final float TOPBAR_BRAND_X = 32f * BOARD_TO_DESIGN;
    /** 顶栏文字基线：54 画板 px。 */
    public static final float TOPBAR_TEXT_Y = 54f * BOARD_TO_DESIGN;
    /** 导航项文字左线：我的游戏 216 / 市场 328 / 设置 408。 */
    public static final float TOPBAR_ITEM_X_0 = 216f * BOARD_TO_DESIGN;
    public static final float TOPBAR_ITEM_X_1 = 328f * BOARD_TO_DESIGN;
    public static final float TOPBAR_ITEM_X_2 = 408f * BOARD_TO_DESIGN;
    /**
     * v0.2.6.4（1220 反馈 3）：三项 tab 原来用固定左线 216/328/408，中文标题比这间距宽，
     * 于是挤在一起。改成「首项左线固定 + 每项按实测字宽 + 固定间距」顺排。
     */
    public static final float TOPBAR_NAV_X = 216f * BOARD_TO_DESIGN;
    public static final float TOPBAR_NAV_GAP = 56f * BOARD_TO_DESIGN;
    /** 导航项触摸热区上下留白。 */
    public static final float TOPBAR_HIT_PAD = 12f * BOARD_TO_DESIGN;
    /** 选中指示条：48×3，位于导航项文字下方 y=85。 */
    public static final float TOPBAR_UNDERLINE_W = 48f * BOARD_TO_DESIGN;
    public static final float TOPBAR_UNDERLINE_H = 3f * BOARD_TO_DESIGN;
    public static final float TOPBAR_UNDERLINE_Y = 85f * BOARD_TO_DESIGN;
    /** 时钟右线 x=1822。 */
    public static final float TOPBAR_CLOCK_RIGHT = 1822f * BOARD_TO_DESIGN;

    /*
     * v0.4.1：设置模块按《玩伴TV UI 设计规范 v1.0》补齐的 token。
     *
     * 规范 §1.2 的文字色阶（#F4F6FA / #C3CBDB / #8A94A6 / #5F6A7D）、§一 的
     * surface-alt / elevated / border-subtle、§三 的圆角五档与 §四 的 4px 焦点描边。
     * 这里统一加 SPEC_ 前缀：旧 token（TEXT_PRIMARY 等）已经喂给大厅/市场/游戏，
     * 本次只做设置模块，不能顺手改全局配色，所以新增而不覆盖。
     */
    public static final int SPEC_SURFACE_ALT = 0xFF1A1F29;
    public static final int SPEC_ELEVATED = 0xFF1E2431;
    public static final int SPEC_BORDER_SUBTLE = 0xFF2A3141;
    public static final int SPEC_NAV_ACTIVE_FILL = 0xFF1B2140;
    public static final int SPEC_TEXT_PRIMARY = 0xFFF4F6FA;
    public static final int SPEC_TEXT_SECONDARY = 0xFFC3CBDB;
    public static final int SPEC_TEXT_TERTIARY = 0xFF8A94A6;
    public static final int SPEC_TEXT_MUTED = 0xFF5F6A7D;
    /* 规范 §四：焦点描边 4px，Outside，brand/primary。 */
    public static final float SPEC_FOCUS_STROKE = 4f * BOARD_TO_DESIGN;
    /* 规范 §三：圆角五档收敛到 0 / 10 / 18 / 24 / 999（直角=0 直接传 0）。 */
    public static final float SPEC_RADIUS_SM = 10f * BOARD_TO_DESIGN;
    public static final float SPEC_RADIUS_LG = 18f * BOARD_TO_DESIGN;
    public static final float SPEC_RADIUS_XL = 24f * BOARD_TO_DESIGN;
    public static final float SPEC_RADIUS_PILL = 999f;
    /* 规范 §2.1：TV 字号阶梯 H1=48 / H2=32 / Body=24 / Caption=20（设计 px）。 */
    public static final float SPEC_TYPE_H1 = 48f * BOARD_TO_DESIGN;
    public static final float SPEC_TYPE_H2 = 32f * BOARD_TO_DESIGN;
    public static final float SPEC_TYPE_BODY = 24f * BOARD_TO_DESIGN;
    public static final float SPEC_TYPE_CAPTION = 20f * BOARD_TO_DESIGN;
}

package tv.wanban.core.ui;

import android.graphics.Typeface;

/**
 * 玩伴 TV 设计 token 唯一源（规范 v2.2，2026-12-25 语义化重构）。
 *
 * <p>参照 Material Design 的角色化 token 思路：颜色按<b>用途</b>命名（{@link Colors}）、
 * 字阶按<b>语义</b>命名（{@link Type}，每条固定 weight / size / lineHeight 三个字段）、
 * 圆角与间距各自成表（{@link Shape} / {@link Space}）。页面与绘制代码只引用 token，
 * 不再各自写死数值——换配色或字阶只改本文件一处，全站生效。
 *
 * <p>三套单位（规范 §0.2）：
 * <ul>
 *   <li>画板 px（设计稿 1920×1080 上的数值）：本类常量注释里的数值都是它；</li>
 *   <li>Canvas 单位：{@code ArcadeView} 固定 1280×720 绘制，{@code 画板 px × 2/3}；
 *       本类对外暴露的 {@code float} 常量（以及带 {@code ()} 的访问方法）已经是 Canvas 单位；</li>
 *   <li>sp / dp：{@code 画板 px ÷ 2}，仅作文字标注口径。</li>
 * </ul>
 *
 * <p>旧常量（{@code BACKGROUND} / {@code TEXT_PRIMARY} / {@code TYPE_*} / {@code SPEC_*} 等）保留为
 * 新语义 token 的别名（规范 §11.3 / §11.4 色值收敛），新代码请直接用 {@link Colors} / {@link Type}。
 */
public final class UiTokens {
    public UiTokens() { }

    /* =====================================================================
     * 零、画板与单位换算（§0.2）
     * ===================================================================== */

    /** 设计画板宽度（1920×1080）。 */
    public static final float BOARD_W = 1920f;
    /** 设计画板高度。 */
    public static final float BOARD_H = 1080f;
    /** 渲染设计空间宽度：ArcadeView 的 Canvas 坐标上限。 */
    public static final float DESIGN_W = 1280f;
    /** 渲染设计空间高度。 */
    public static final float DESIGN_H = 720f;
    /** 画板 px → Canvas 单位的换算系数（1280 / 1920 = 2/3）。 */
    public static final float BOARD_TO_DESIGN = DESIGN_W / BOARD_W;
    /** 画板 px → dp 的换算系数（dp = 画板 px ÷ 2）。 */
    public static final float BOARD_TO_DP = 0.5f;

    /** 画板 px 直接换算成 Canvas 单位，便于照设计稿原值书写。 */
    public static float fromBoard(float boardPx) {
        return boardPx * BOARD_TO_DESIGN;
    }

    /* =====================================================================
     * 一、颜色角色（§1，共 48 个变量）
     * ===================================================================== */

    /**
     * 语义色板（48 个）：命名按用途分层，取值见规范 §1.1 – §1.6。
     * 透明度一律用 {@link #alpha(int, float)} 按百分比叠加（§1.7）。
     */
    public static final class Colors {
        private Colors() { }

        /* §1.1 基础色板（11） */
        public static final int BG_BASE = 0xFF0A0C11;
        public static final int BG_SURFACE = 0xFF161A23;
        public static final int BG_SURFACE_ALT = 0xFF1A1F29;
        public static final int BG_ELEVATED = 0xFF1E2431;
        public static final int BG_OVERLAY = 0xFF1E2431;
        public static final int BORDER_OUTLINE = 0xFF2C3341;
        public static final int BORDER_SUBTLE = 0xFF2A3141;
        /**
         * 主色（焦点 / 主按钮 / 选中 tab / 下载中状态点）。<b>非 final</b>：由 {@link Theme#apply()} 写入，
         * 随大厅主题切换（多色主题，2026-12-29）；默认值为极光蓝。
         */
        public static int BRAND_PRIMARY = 0xFF6E7CFF;
        /** 次强调琥珀（可更新徽标 / FC 标签 / 金色提示），四套主题都不变。 */
        public static final int BRAND_ACCENT = 0xFFFFC46B;
        /** 成功态。非 final：随主题切换（绿主题走青绿、粉色走薄荷青）。 */
        public static int STATUS_SUCCESS = 0xFF4ADE9B;
        public static final int STATUS_ERROR = 0xFFFF7A7A;

        /* §1.2 文字色阶（4） */
        public static final int TEXT_PRIMARY = 0xFFF4F6FA;
        public static final int TEXT_SECONDARY = 0xFFC3CBDB;
        public static final int TEXT_TERTIARY = 0xFF8A94A6;
        public static final int TEXT_MUTED = 0xFF5F6A7D;

        /* §1.3 手机手柄专用（6） */
        public static final int HANDHELD_BTN_FILL = 0xFF4E5B78;
        public static final int HANDHELD_BTN_LABEL = 0xFF93A6C8;
        public static final int HANDHELD_ACCENT_YELLOW = 0xFFF2C14E;
        public static final int HANDHELD_ACCENT_BLUE = 0xFF4D8DFF;
        public static final int HANDHELD_ACCENT_RED = 0xFFFF6B6B;
        public static final int HANDHELD_ACCENT_ORANGE = 0xFFF0A33C;

        /* §1.4 统一图标卡（2 个语义色 + 16 个回退色） */
        public static final int CARD_PLATE_NEUTRAL = 0xFF1C2230;
        public static final int STATUS_NOTIFY = 0xFFFF5A5A;

        /* §1.6 v2.2 补充（9） */
        public static final int BG_INSET = 0xFF12161C;
        public static final int BG_INPUT = 0xFF0F1319;
        /** 焦点提亮底。非 final：随主题切换（默认蓝灰，其他主题按主色淡染）。 */
        public static int BG_FOCUS = 0xFF222A3A;
        /** 选中态底。非 final：随主题切换。 */
        public static int BG_SELECTED = 0xFF2A3345;
        public static final int BORDER_DANGER = 0xFF3A2A33;
        public static final int TEXT_DISABLED = 0xFF4A5468;
        /** 二维码纸底：纯白唯一例外（§1.5）。 */
        public static final int QR_PAPER = 0xFFFFFFFF;
        /** 白色透明叠层基色：只按 §1.7 百分比使用。 */
        public static final int OVERLAY_WHITE = 0xFFFFFFFF;
        /** 遮罩基色：只按 §1.7 百分比使用。 */
        public static final int OVERLAY_SCRIM = 0xFF000000;

        /** 回退色板 8 对：低饱和暗色作背景块、柔和偏暗色作图标底（顺序固定，哈希取模用）。 */
        public static final int[] FALLBACK_PLATE = {
                0xFF262C3B, 0xFF2A283B, 0xFF243334, 0xFF242F3D,
                0xFF35302A, 0xFF233338, 0xFF312933, 0xFF342B2B,
        };
        /** 回退色板图标底：降饱和、偏暗的柔和色（白字对比度 ≥ 4.5），与 {@link #FALLBACK_PLATE} 一一对应。 */
        public static final int[] FALLBACK_ICON = {
                0xFF56648C, 0xFF6B5E8C, 0xFF467265, 0xFF4C6D94,
                0xFF8A6B4A, 0xFF46727F, 0xFF87607A, 0xFF8C605B,
        };
        /** 回退色板名称（与下标一一对应，供文档与测试核对）。 */
        public static final String[] FALLBACK_NAMES = {
                "indigo", "purple", "green", "blue", "orange", "cyan", "rose", "red",
        };
    }

    /** Low-strength theme color over an opaque panel, without a bright white focus fill. */
    public static int tintSurface(int base, float strength) {
        float amount = Math.max(0f, Math.min(1f, strength));
        int tint = Colors.BRAND_PRIMARY;
        int red = Math.round(((base >> 16) & 255) * (1f - amount) + ((tint >> 16) & 255) * amount);
        int green = Math.round(((base >> 8) & 255) * (1f - amount) + ((tint >> 8) & 255) * amount);
        int blue = Math.round((base & 255) * (1f - amount) + (tint & 255) * amount);
        return 0xff000000 | (red << 16) | (green << 8) | blue;
    }

    /**
     * 透明度叠层（§1.7）：{@code <token> @N%}，alpha = round(N% × 255)。
     * @param color 基础 token 色
     * @param percent 百分比（0–100）
     */
    public static int alpha(int color, float percent) {
        int a = Math.round(Math.max(0f, Math.min(100f, percent)) / 100f * 255f);
        return (color & 0x00FFFFFF) | (a << 24);
    }

    /**
     * 写入当前主题的 4 个可切换语义色（由 {@link Theme#apply()} 调用，2026-12-29 多色主题）。
     * 同时刷新旧别名，避免直接引用 {@code PRIMARY} / {@code SUCCESS} / {@code FOCUS_SURFACE} 的
     * 大厅弹层（如 HallExitPrompt）停留在旧值。结构性暗色底与文字色阶不受影响。
     */
    public static void applyTheme(int primary, int success, int bgSelected, int bgFocus) {
        Colors.BRAND_PRIMARY = primary;
        Colors.STATUS_SUCCESS = success;
        Colors.BG_SELECTED = bgSelected;
        Colors.BG_FOCUS = bgFocus;
        PRIMARY = primary;
        SUCCESS = success;
        FOCUS_SURFACE = bgFocus;
        TOPBAR_TAB_FOCUS_FILL = bgSelected;
    }

    /* =====================================================================
     * 二、语义字阶（§2.2，15 个 TV token；手机 H5 字阶见 §2.5 不进本表）
     * ===================================================================== */

    /**
     * 一条字阶样式：字号 / 行高按<b>画板 px</b>存储，取用时经 {@link #size()} /
     * {@link #lineHeight()} 换算成 Canvas 单位。改一个 token 的 size，所有引用处同时生效。
     */
    public static final class TypeToken {
        /** 字重（400 / 500 / 600 / 700）。 */
        public final int weight;
        /** 字号（画板 px）。 */
        public final float sizePx;
        /** 行高（画板 px）。 */
        public final float lineHeightPx;
        /** 字距（em 比例，默认 0）。 */
        public final float letterSpacingEm;

        public TypeToken(int weight, float sizePx, float lineHeightPx) {
            this(weight, sizePx, lineHeightPx, 0f);
        }

        public TypeToken(int weight, float sizePx, float lineHeightPx, float letterSpacingEm) {
            this.weight = weight;
            this.sizePx = sizePx;
            this.lineHeightPx = lineHeightPx;
            this.letterSpacingEm = letterSpacingEm;
        }

        /** 字号（Canvas 单位）。 */
        public float size() { return sizePx * BOARD_TO_DESIGN; }
        /** 行高（Canvas 单位）。 */
        public float lineHeight() { return lineHeightPx * BOARD_TO_DESIGN; }
        /** 字号（sp = 画板 px ÷ 2）。 */
        public int sizeSp() { return Math.round(sizePx / 2f); }
        /** 行高（sp）。 */
        public int lineHeightSp() { return Math.round(lineHeightPx / 2f); }
        /** 字重对应的 Typeface。 */
        public Typeface typeface() { return typefaceForWeight(weight); }
        /** 派生同尺寸、换字重的样式（如卡片名称焦点态 500 → 600）。 */
        public TypeToken withWeight(int newWeight) {
            return new TypeToken(newWeight, sizePx, lineHeightPx, letterSpacingEm);
        }
        /** 字距（Canvas 单位，按字号换算）。 */
        public float letterSpacing() { return letterSpacingEm * size(); }

        /**
         * 以「盒子顶边」求文字基线（Canvas 单位）：在行高盒内垂直居中，
         * 避免加粗 / 常规切换或行高变化时文字上下跳位。
         */
        public float baseline(float top) {
            return top + (lineHeight() - size()) / 2f + size() * 0.8f;
        }

        /** 同上，入参为画板 px，返回画板 px（供设计坐标写法使用）。 */
        public float baselinePx(float topPx) {
            return topPx + (lineHeightPx - sizePx) / 2f + sizePx * 0.8f;
        }
    }

    /** 字重 → Typeface（Android 侧可用字族有限：400 normal / 500·600 medium / 700 bold）。 */
    public static Typeface typefaceForWeight(int weight) {
        if (weight >= 700) return Typeface.create("sans-serif", Typeface.BOLD);
        if (weight >= 500) return Typeface.create("sans-serif-medium", Typeface.NORMAL);
        return Typeface.create("sans-serif", Typeface.NORMAL);
    }

    /** TV 语义字阶（§2.2，15 个 token）。 */
    public static final class Type {
        private Type() { }

        public static final TypeToken TV_DISPLAY_L = new TypeToken(700, 72f, 88f);
        public static final TypeToken TV_DISPLAY_M = new TypeToken(700, 64f, 80f);
        public static final TypeToken TV_DISPLAY_S = new TypeToken(700, 56f, 72f);
        public static final TypeToken TV_HEADLINE_L = new TypeToken(600, 48f, 64f);
        public static final TypeToken TV_HEADLINE_M = new TypeToken(600, 40f, 56f);
        public static final TypeToken TV_HEADLINE_S = new TypeToken(500, 36f, 48f);
        public static final TypeToken TV_TITLE_L = new TypeToken(500, 36f, 48f);
        public static final TypeToken TV_TITLE_M = new TypeToken(500, 32f, 44f);
        public static final TypeToken TV_TITLE_S = new TypeToken(500, 28f, 40f);
        public static final TypeToken TV_BODY_L = new TypeToken(400, 32f, 48f);
        public static final TypeToken TV_BODY_M = new TypeToken(400, 28f, 40f);
        public static final TypeToken TV_BODY_S = new TypeToken(400, 24f, 36f);
        public static final TypeToken TV_LABEL_L = new TypeToken(500, 28f, 36f);
        public static final TypeToken TV_LABEL_M = new TypeToken(500, 24f, 32f);
        public static final TypeToken TV_LABEL_S = new TypeToken(500, 24f, 32f);

        /** 全表（顺序固定：字号从大到小），供测试遍历核对。 */
        public static final TypeToken[] ALL = {
                TV_DISPLAY_L, TV_DISPLAY_M, TV_DISPLAY_S,
                TV_HEADLINE_L, TV_HEADLINE_M, TV_HEADLINE_S,
                TV_TITLE_L, TV_TITLE_M, TV_TITLE_S,
                TV_BODY_L, TV_BODY_M, TV_BODY_S,
                TV_LABEL_L, TV_LABEL_M, TV_LABEL_S,
        };
        /** 全表名称，与 {@link #ALL} 一一对应。 */
        public static final String[] NAMES = {
                "type/tv/display-l", "type/tv/display-m", "type/tv/display-s",
                "type/tv/headline-l", "type/tv/headline-m", "type/tv/headline-s",
                "type/tv/title-l", "type/tv/title-m", "type/tv/title-s",
                "type/tv/body-l", "type/tv/body-m", "type/tv/body-s",
                "type/tv/label-l", "type/tv/label-m", "type/tv/label-s",
        };
    }

    /** 回退色板取色下标：名称哈希对 8 取模（§14.5，同一条目颜色固定）。 */
    public static int fallbackIndex(String name) {
        int hash = name == null ? 0 : Math.abs(name.hashCode());
        return hash % Colors.FALLBACK_PLATE.length;
    }

    /** 回退色板 → 背景块色（深色）。 */
    public static int fallbackPlate(String name) { return Colors.FALLBACK_PLATE[fallbackIndex(name)]; }

    /** 回退色板 → 图标底色（亮色）。 */
    public static int fallbackIcon(String name) { return Colors.FALLBACK_ICON[fallbackIndex(name)]; }

    /* =====================================================================
     * 三、圆角（§3.2 五档 + 组件级例外）
     * ===================================================================== */

    /** 圆角 token：五档收敛 0 / 10 / 18 / 24 / 999，另加登记在案的组件例外档。 */
    public static final class Shape {
        private Shape() { }

        public static final float NONE = 0f;
        public static final float BUTTON = 10f * BOARD_TO_DESIGN;
        public static final float CARD = 18f * BOARD_TO_DESIGN;
        public static final float SHEET = 24f * BOARD_TO_DESIGN;
        public static final float PILL = 999f;

        /* 组件级例外（§3.2，只限登记组件，不得扩散） */
        /** 九宫格格（暂停面板 / 详情操作区）14px。 */
        public static final float GRID_CELL = 14f * BOARD_TO_DESIGN;
        /** 页头按钮（市场源 / 配置）、二维码载体卡 16px。 */
        public static final float HEADER_BUTTON = 16f * BOARD_TO_DESIGN;
        /** 页头「搜索」胶囊按钮 26px。 */
        public static final float SEARCH_PILL = 26f * BOARD_TO_DESIGN;
        /** 统一图标卡方形图标 28px。 */
        public static final float CARD_ICON = 28f * BOARD_TO_DESIGN;
        /** 统一图标卡长条背景块 32px。 */
        public static final float CARD_PLATE = 32f * BOARD_TO_DESIGN;
    }

    /* =====================================================================
     * 四、间距与安全区（§3.1 / §4）
     * ===================================================================== */

    /** 间距 / 安全区 token（Canvas 单位）。 */
    public static final class Space {
        private Space() { }

        public static final float XS = 4f * BOARD_TO_DESIGN;
        public static final float SM = 8f * BOARD_TO_DESIGN;
        public static final float MD = 16f * BOARD_TO_DESIGN;
        public static final float LG = 24f * BOARD_TO_DESIGN;
        public static final float XL = 40f * BOARD_TO_DESIGN;

        /** 安全边距：左右 ≥ 96px（48dp）——对齐 Google TV 过扫描安全区（§4）。 */
        public static final float SAFE_X = 96f * BOARD_TO_DESIGN;
        /** 安全边距：上下 ≥ 54px（27dp）。 */
        public static final float SAFE_Y = 54f * BOARD_TO_DESIGN;
        /** 内容区左右内边距 128px（页面布局留白，与安全区不冲突）。 */
        public static final float CONTENT_PAD = 128f * BOARD_TO_DESIGN;
        /** 顶部导航栏高 88px。 */
        public static final float TOPBAR_H = 88f * BOARD_TO_DESIGN;
    }

    /* =====================================================================
     * 五、兼容别名（旧常量 → 新语义 token；§11.3 / §11.4 色值收敛）
     * ===================================================================== */

    /* 颜色：色值以规范 v2.2 为准（§1.5 历史双值收口）。非 final 的四项随大厅主题切换。 */
    public static final int BACKGROUND = Colors.BG_BASE;
    public static final int SURFACE = Colors.BG_SURFACE;
    public static final int SURFACE_ELEVATED = Colors.BG_ELEVATED;
    public static final int OUTLINE = Colors.BORDER_OUTLINE;
    public static int PRIMARY = Colors.BRAND_PRIMARY;
    public static final int ACCENT = Colors.BRAND_ACCENT;
    public static int SUCCESS = Colors.STATUS_SUCCESS;
    public static final int ERROR = Colors.STATUS_ERROR;
    public static final int TEXT_PRIMARY = Colors.TEXT_PRIMARY;
    public static final int TEXT_SECONDARY = Colors.TEXT_SECONDARY;
    public static final int TEXT_MUTED = Colors.TEXT_MUTED;
    public static final int TEXT_TERTIARY = Colors.TEXT_TERTIARY;
    public static final int OUTLINE_SOFT = 0x332C3341;
    public static final int ERROR_SOFT = 0x70FF7A7A;
    /** 弹层遮罩（旧：背景色 80%）；新代码用 {@code alpha(OVERLAY_SCRIM, 50/55/60)}。 */
    public static final int SCRIM = 0xCC0A0C11;

    /* 虚拟按键（§12.6：浮层原生坐标口径，保留）。
     * 手机手柄浮层是外置配色，固定沿用原蓝色主色，不随大厅主题切换（2026-12-29）。
     * PAD_FILL_ON 仍是 0x996E7CFF（#6E7CFF @60%），PAD_PRIMARY / PAD_SUCCESS 供 PhonePadDialog 使用。 */
    public static final int PAD_PRIMARY = 0xFF6E7CFF;
    public static final int PAD_SUCCESS = 0xFF4ADE9B;
    public static final int PAD_FOCUS_SURFACE = 0xFF222A3A;
    public static final int PAD_FILL = 0x4D1F2531;
    public static final int PAD_FILL_DIM = 0x331F2531;
    public static final int PAD_FILL_ON = 0x996E7CFF;
    public static final int PAD_FILL_SOFT = 0x8D2C3341;
    public static final int PAD_EDGE = 0x992C3341;

    /* 导航栏 */
    public static final int RAIL_BG = 0xFF0D1017;
    public static final int RAIL_ITEM_TEXT = Colors.TEXT_TERTIARY;
    public static final int RAIL_ITEM_TEXT_ON = Colors.TEXT_PRIMARY;
    public static final int TOPBAR_BG = 0xFF0D1017;
    public static final int TOPBAR_LINE = 0xFF1A1F29;
    public static int TOPBAR_TAB_FOCUS_FILL = Colors.BG_SELECTED;

    /* 间距 / 边距 */
    public static final float UNIT = 4f * BOARD_TO_DESIGN;
    public static final float PAGE_MARGIN = Space.SAFE_X;
    public static final float CARD_GAP = 24f * BOARD_TO_DESIGN;
    public static final float TOPBAR_H = Space.TOPBAR_H;
    public static final float CONTENT_LEFT = Space.CONTENT_PAD;
    public static final float CONTENT_RIGHT = DESIGN_W - Space.CONTENT_PAD;
    public static final float CONTENT_W = CONTENT_RIGHT - CONTENT_LEFT;
    public static final float CONTENT_TOP = 170f;
    public static final float CONTENT_BOTTOM = 640f;
    public static final float CARD_COL_W = (CONTENT_W - CARD_GAP) / 2f;

    /* 圆角兼容名 */
    public static final float RADIUS_CARD = Shape.CARD;
    public static final float RADIUS_SHEET = Shape.SHEET;

    /* 焦点态（§5.2 / §3.3：4px Outside + 上浮 3px + 140ms ease-out，不缩放） */
    public static final float FOCUS_STROKE = 4f * BOARD_TO_DESIGN;
    public static int FOCUS_SURFACE = Colors.BG_FOCUS;
    public static final float TOPBAR_TAB_FOCUS_STROKE = FOCUS_STROKE;
    public static final float FOCUS_LIFT = 3f * BOARD_TO_DESIGN;
    public static final long FOCUS_ANIM_MS = 140L;
    public static final float FOCUS_EASE_X1 = 0f;
    public static final float FOCUS_EASE_Y1 = 0f;
    public static final float FOCUS_EASE_X2 = 0.58f;
    public static final float FOCUS_EASE_Y2 = 1f;
    public static final float FOCUS_SCALE = 1f;

    /* 旧 v4 竖排 rail 的尺寸（v4 已取消左侧 rail，保留常量避免测试与旧引用断裂） */
    public static final float NAV_RAIL_W = 104f * BOARD_TO_DESIGN;
    public static final float CONTENT_PAD_LEFT = 84f * BOARD_TO_DESIGN;
    public static final float RAIL_X = 16f * BOARD_TO_DESIGN;
    public static final float RAIL_ITEM_W = 72f * BOARD_TO_DESIGN;
    public static final float RAIL_ITEM_H = 76f * BOARD_TO_DESIGN;
    public static final float RAIL_TOP = 108f * BOARD_TO_DESIGN;
    public static final float RAIL_ITEM_GAP = 12f * BOARD_TO_DESIGN;
    public static final float RAIL_RADIUS = 14f * BOARD_TO_DESIGN;
    public static final float RAIL_ACTIVE_BAR_X = 0f;
    public static final float RAIL_ACTIVE_BAR_Y = 118f * BOARD_TO_DESIGN;
    public static final float RAIL_ACTIVE_BAR_W = 3f * BOARD_TO_DESIGN;
    public static final float RAIL_ACTIVE_BAR_H = 56f * BOARD_TO_DESIGN;
    public static final float RAIL_LOGO_X = 30f * BOARD_TO_DESIGN;
    public static final float RAIL_LOGO_Y = 34f * BOARD_TO_DESIGN;
    public static final float RAIL_LOGO_SIZE = 44f * BOARD_TO_DESIGN;
    public static final float RAIL_LOGO_RADIUS = 12f * BOARD_TO_DESIGN;
    public static final float RAIL_LOGO_TEXT = 22f * BOARD_TO_DESIGN;
    public static final float SCROLLBAR_W = 8f;

    /* 顶部横向导航栏（§14.1：品牌字标 + 我的/市场/设置 + 搜索按钮 + 时钟） */
    public static final float TOPBAR_LINE_H = 1f;
    public static final float TOPBAR_LOGO_X = 32f * BOARD_TO_DESIGN;
    public static final float TOPBAR_LOGO_Y = 22f * BOARD_TO_DESIGN;
    public static final float TOPBAR_LOGO_SIZE = 44f * BOARD_TO_DESIGN;
    public static final float TOPBAR_LOGO_RADIUS = 12f * BOARD_TO_DESIGN;
    public static final float TOPBAR_LOGO_TEXT = 22f * BOARD_TO_DESIGN;
    public static final float TOPBAR_BRAND_X = 32f * BOARD_TO_DESIGN;
    public static final float TOPBAR_TEXT_Y = 54f * BOARD_TO_DESIGN;
    public static final float TOPBAR_ITEM_X_0 = 216f * BOARD_TO_DESIGN;
    public static final float TOPBAR_ITEM_X_1 = 328f * BOARD_TO_DESIGN;
    public static final float TOPBAR_ITEM_X_2 = 408f * BOARD_TO_DESIGN;
    public static final float TOPBAR_NAV_X = 216f * BOARD_TO_DESIGN;
    public static final float TOPBAR_NAV_GAP = 56f * BOARD_TO_DESIGN;
    public static final float TOPBAR_HIT_PAD = 12f * BOARD_TO_DESIGN;
    public static final float TOPBAR_UNDERLINE_W = 48f * BOARD_TO_DESIGN;
    public static final float TOPBAR_UNDERLINE_H = 3f * BOARD_TO_DESIGN;
    public static final float TOPBAR_UNDERLINE_Y = 85f * BOARD_TO_DESIGN;
    /** 时钟右线 1792（右侧给搜索胶囊让位，见 §14.1）。 */
    public static final float TOPBAR_CLOCK_RIGHT = 1792f * BOARD_TO_DESIGN;
    /** 搜索胶囊按钮：132×52 r26，位于导航条右侧 y=18。 */
    public static final float TOPBAR_SEARCH_W = 132f * BOARD_TO_DESIGN;
    public static final float TOPBAR_SEARCH_H = 52f * BOARD_TO_DESIGN;
    public static final float TOPBAR_SEARCH_Y = 18f * BOARD_TO_DESIGN;
    /** 搜索按钮右缘 x=1620 画板 px（0.5.2.8 反馈 7：左移与右侧时钟拉开间距）。 */
    public static final float TOPBAR_SEARCH_RIGHT = 1620f * BOARD_TO_DESIGN;

    /* 旧字阶（v1 弹窗/暂停面板沿用；单位 Canvas）——数值对齐 §2.2 语义字阶 */
    /** @deprecated 改用 {@link Type#TV_DISPLAY_M}。 */
    @Deprecated public static final float TYPE_DISPLAY = Type.TV_DISPLAY_M.size();
    /** @deprecated 改用 {@link Type#TV_HEADLINE_M}。 */
    @Deprecated public static final float TYPE_TITLE = Type.TV_HEADLINE_M.size();
    /** @deprecated 改用 {@link Type#TV_HEADLINE_L}。 */
    @Deprecated public static final float TYPE_SUBTITLE = Type.TV_HEADLINE_L.size();
    /** @deprecated 改用 {@link Type#TV_TITLE_L}。 */
    @Deprecated public static final float TYPE_BODY = Type.TV_TITLE_L.size();
    /** @deprecated 改用 {@link Type#TV_BODY_L}。 */
    @Deprecated public static final float TYPE_CAPTION = Type.TV_BODY_L.size();

    /* 旧 SP_*（sp 值，对应 §2.2 的 sp 列） */
    public static final int SP_DISPLAY = 32;
    public static final int SP_TITLE = 20;
    public static final int SP_SUBTITLE = 24;
    public static final int SP_BODY = 16;
    public static final int SP_CAPTION = 12;

    /* 设置模块旧 SPEC_* 别名（SettingsScreen 迁移期保留；新代码用 Colors / Type / Shape / Space） */
    public static final int SPEC_SURFACE_ALT = Colors.BG_SURFACE_ALT;
    public static final int SPEC_ELEVATED = Colors.BG_ELEVATED;
    public static final int SPEC_BORDER_SUBTLE = Colors.BORDER_SUBTLE;
    public static final int SPEC_NAV_ACTIVE_FILL = 0xFF1B2140;
    public static final int SPEC_TEXT_PRIMARY = Colors.TEXT_PRIMARY;
    public static final int SPEC_TEXT_SECONDARY = Colors.TEXT_SECONDARY;
    public static final int SPEC_TEXT_TERTIARY = Colors.TEXT_TERTIARY;
    public static final int SPEC_TEXT_MUTED = Colors.TEXT_MUTED;
    public static final float SPEC_FOCUS_STROKE = FOCUS_STROKE;
    public static final float SPEC_RADIUS_SM = Shape.BUTTON;
    public static final float SPEC_RADIUS_LG = Shape.CARD;
    public static final float SPEC_RADIUS_XL = Shape.SHEET;
    public static final float SPEC_RADIUS_PILL = Shape.PILL;
    public static final float SPEC_TYPE_H1 = Type.TV_DISPLAY_S.size();
    public static final float SPEC_TYPE_H2 = Type.TV_HEADLINE_M.size();
    public static final float SPEC_TYPE_BODY = Type.TV_BODY_M.size();
    public static final float SPEC_TYPE_CAPTION = Type.TV_LABEL_M.size();
}

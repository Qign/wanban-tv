package tv.wanban.sdk;
import tv.wanban.core.ui.UiTokens;

/**
 * 小游戏内配色（v0.3.0.2）。
 *
 * <p>大厅配色见 {@link UiTokens}：暗色底 + 低饱和的紫蓝/琥珀强调色，服务的是"看板 + 卡片"，
 * 强调色本来只用于少量焦点元素。上一版 UI 改版把大厅 token 直接铺进小游戏画面后，问题暴露得很明显：
 * 游戏底、棋盘底、场地底三个层次都取自同一套暗色，色差在 0x10 上下；车辆/砖块/方块用 OUTLINE 画，
 * 与路面几乎同色；五子棋黑子原本用 SURFACE_ELEVATED 画，和棋盘底完全同色，等于看不见。
 *
 * <p>因此小游戏改用自己的调色板，和大厅解耦：
 * <ul>
 *   <li>底色比大厅更亮一档（#101A20），棋盘/场地再亮两档，保证"底 → 场地 → 元素"三级可区分；</li>
 *   <li>强调色换成更高饱和但亮度受控的青绿/琥珀/番茄红，屏幕上不会过曝，也不刺眼；</li>
 *   <li>文字色整体提亮，暗底上的小字号（17~19px）也能看清。</li>
 * </ul>
 *
 * <p>约束：本类只允许放"颜色"，排版/间距/圆角仍然来自 {@link UiTokens}，
 * 小游戏绘制类请用 {@code import static tv.wanban.arcade.GamePalette.*;}，
 * 需要圆角或字号时再单独 {@code import static tv.wanban.arcade.UiTokens.RADIUS_CARD;}。
 */
public final class GamePalette {
    public GamePalette() {
    }

    /** 小游戏通用底色：比大厅 #0A0C11 亮一档的深蓝绿，避免整屏发黑。 */
    public static final int BACKGROUND = 0xFF101A20;
    /** 棋盘 / 场地底。 */
    public static final int SURFACE = 0xFF1B2A31;
    /** 抬升面（棋盘外框、遮罩面板、砖块等），与 SURFACE 有明显色差。 */
    public static final int SURFACE_ELEVATED = 0xFF263A42;
    /** 分隔线 / 网格 / 障碍描边。 */
    public static final int OUTLINE = 0xFF3E5A63;

    /** 主强调：青绿，用于玩家、标题、选中态。 */
    public static final int PRIMARY = 0xFF4FD8C4;
    /** 次强调：琥珀，用于分数、收集物、提示重点。 */
    public static final int ACCENT = 0xFFFFC14D;
    /** 正向反馈：草绿。 */
    public static final int SUCCESS = 0xFF7BD44F;
    /** 危险 / 失败：番茄红，比大厅 #FF7A7A 更饱和但不刺眼。 */
    public static final int ERROR = 0xFFFF7A6B;

    public static final int TEXT_PRIMARY = 0xFFF4F8FA;
    public static final int TEXT_SECONDARY = 0xFFC6D4D9;
    public static final int TEXT_MUTED = 0xFF8FA3AB;

    /** 半透明遮罩：比大厅更暗一点，压在彩色游戏画面上不糊。 */
    public static final int SCRIM = 0xC0101A20;
    public static final int OUTLINE_SOFT = 0x4D3E5A63;
    public static final int ERROR_SOFT = 0x80FF7A6B;
    /** 选中态底板，与 UiTokens.FOCUS_SURFACE 语义一致，但取小游戏自己的层级。 */
    public static final int FOCUS_SURFACE = SURFACE_ELEVATED;

    // ---- 2048 方块色阶：空 → 低值冷色 → 高值暖色 → 极高值紫 ----
    public static final int TILE_EMPTY = 0xFF22333A;
    public static final int TILE_2 = 0xFF2E4A52;
    public static final int TILE_4 = 0xFF38626B;
    public static final int TILE_8 = 0xFF2E8F8A;
    public static final int TILE_16 = 0xFF2FA57F;
    public static final int TILE_32 = 0xFFC98B3A;
    public static final int TILE_64 = 0xFFE0A03C;
    public static final int TILE_128 = 0xFF8FBF4A;
    public static final int TILE_256 = 0xFF6FCF52;
    public static final int TILE_512 = 0xFF3FC7A6;
    public static final int TILE_1024 = 0xFF4BA8E8;
    public static final int TILE_2048 = 0xFFB07CE8;
    /** 亮色方块上的深色数字，避免白字泛白看不清。 */
    public static final int TILE_TEXT_DARK = 0xFF10202A;

    // ---- 五子棋 ----
    /** 黑子：极深蓝灰 + 浅色描边，与棋盘底 SURFACE_ELEVATED 区分。 */
    public static final int STONE_BLACK = 0xFF0F1E26;
    /** 白子。 */
    public static final int STONE_WHITE = 0xFFEDF3F5;

    // ---- 推箱子 ----
    public static final int WALL = 0xFF6D8F99;
    public static final int FLOOR = 0xFF1B2A31;
    public static final int BOX = 0xFFB26B3E;
    public static final int GOAL = ACCENT;
}

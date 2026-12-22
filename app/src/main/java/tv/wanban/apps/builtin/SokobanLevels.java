package tv.wanban.apps.builtin;

/** Original small maps, padded to the same TV board size. x goal, b box, p player. */
public final class SokobanLevels {
    public static final String[][] ALL = {
        {"#########", "#.......#", "#.pbx...#", "#.......#", "#########"},
        {"#########", "#...x...#", "#.......#", "#.b...p.#", "#.......#", "#.......#", "#########"},
        {"#########", "#..x....#", "#..#....#", "#.b#..p.#", "#..#....#", "#.......#", "#########"},
        {"#########", "#..x...x#", "#.......#", "#.b...b.#", "#...p...#", "#.......#", "#########"},
        {"#########", "#..x...x#", "#..###..#", "#.b...b.#", "#..p....#", "#.......#", "#########"},
        {"#########", "#...x..x#", "#..#.#..#", "#.b...b.#", "#..p....#", "#.......#", "#########"},
        {"#########", "#..x.x..#", "#...#...#", "#.b.b.b.#", "#...p...#", "#..x....#", "#########"},
        {"#########", "#..x.x..#", "#..###..#", "#.b.b.b.#", "#...p...#", "#..x....#", "#########"}
    };

    static String[] padded(int index) {
        String[] source = ALL[index];
        String[] result = new String[8];
        for (int r=0;r<8;r++) {
            String row = r < source.length ? source[r] : "";
            StringBuilder out = new StringBuilder(row);
            while (out.length()<11) out.append('#');
            result[r]=out.toString();
        }
        return result;
    }
}

package tv.wanban.arcade;

/** Original small maps, padded to the same TV board size. x goal, b box, p player. */
final class SokobanLevels {
    static final String[][] ALL = {
        {"#########", "#.......#", "#.pbx...#", "#.......#", "#########"},
        {"#########", "#.......#", "#.p.b.x.#", "#.......#", "#########"},
        {"#########", "#.......#", "#.p.b.x.#", "#.......#", "#.b.x...#", "#.......#", "#########"},
        {"#########", "#.......#", "#.p.b.x.#", "#.......#", "#.b.x...#", "#.......#", "#########"},
        {"#########", "#.......#", "#.p.b.x.#", "#.......#", "#.b.x...#", "#.......#", "#.b.x...#", "#########"},
        {"#########", "#.......#", "#.pbb.xx#", "#.......#", "#.b.x...#", "#.......#", "#########"},
        {"#########", "#.......#", "#.p.b.x.#", "#.......#", "#.bb.xx.#", "#.......#", "#.b.x...#", "#########"},
        {"#########", "#.......#", "#.pbb.xx#", "#.......#", "#.b.x...#", "#.......#", "#########"}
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

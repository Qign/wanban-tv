package tv.wanban.arcade;

/** Capabilities describe gameplay; the hall itself supports all four input devices. */
final class GameCatalog {
    static final int REMOTE=1, KEYBOARD=2, GAMEPAD=4, MOUSE=8;
    static final String[] TITLES={"贪吃蛇","坦克大战","俄罗斯方块","2048","打砖块","五子棋","推箱子","斗地主 · 练习","小恐龙","迷宫追逐","天天过马路","飞机大战","黄金矿工"};
    static final String[] ICONS={"S","T","方","2048","球","五","箱","牌","恐","迷","路","机","金"};
    static boolean immersive(int game) { return game==2 || game==5 || game==9 || game==11 || game==12; }
    static boolean mouse(int game) { return game==0 || game==5 || game==6 || game==8 || game==9; }
    static int devices(int game) { return KEYBOARD | GAMEPAD | (game==2 ? 0 : REMOTE) | (mouse(game)?MOUSE:0); }
    static float cardX(int index) { return 52 + index%3*395; }
    static float cardY(int index) { return 134 + index/3*100; }
    static int cardAt(float x,float y) {
        for(int i=0;i<TITLES.length;i++) if(inside(x,y,cardX(i),cardY(i),370,90)) return i;
        return -1;
    }
    static boolean inside(float x,float y,float left,float top,float width,float height) {
        return x>=left && x<left+width && y>=top && y<top+height;
    }
}

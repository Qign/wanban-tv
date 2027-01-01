package tv.wanban.core.hall;

import org.junit.Test;
import java.util.*;
import tv.wanban.sdk.InputSpec;
import tv.wanban.sdk.PauseAction;
import tv.wanban.service.market.*;
import tv.wanban.service.rom.*;
import static org.junit.Assert.*;

public class ContentMetadataTest {
    private static final String ITEM = "{\"id\":\"fc.test\",\"name\":\"测试\",\"file\":\"测试.nes\",\"size\":4096";
    private String index(int format, String rows, String extra) {
        return "{\"version\":" + format + ",\"repo\":\"https://example.org/\",\"items\":[" + rows + "]" + extra + "}";
    }
    private String modern(String fields) { return ITEM + ",\"type\":\"game\",\"kind\":\"EMU\",\"platform\":\"nes\"" + fields + "}"; }

    @Test public void legacyControlsBecomeInstructionsWithoutInventingAnIntroduction() throws Exception {
        RomEntry item = RomIndex.parse(index(1, ITEM + ",\"type\":\"STG\",\"controls\":\"方向移动\\nA 开火\",\"remote\":true}", "")).entries.get("fc.test");
        assertEquals("shooter", item.content.category); assertEquals("game", item.content.type);
        assertEquals("EMU", item.content.kind); assertEquals("nes", item.content.platform);
        assertEquals("方向移动\nA 开火", item.content.instructions); assertEquals("", item.content.desc);
        assertTrue(item.remote); assertNull(item.input); assertEquals(4096, item.bytes);
    }
    @Test public void legacyCategoriesHaveOneCanonicalMapping() {
        String[] old={"ACT","STG","PUZ","RAC","RPG","ARPG","FTG","SPT","TAB","UNKNOWN"};
        String[] expected={"action","shooter","puzzle","racing","rpg","rpg","fighting","sports","board-card",""};
        for(int i=0;i<old.length;i++)assertEquals(expected[i],ContentInfo.legacyCategory(old[i]));
    }
    @Test public void minimalV3OmitsOptionalMetadataAndKeepsIdentity() throws Exception {
        RomEntry item=RomIndex.parse(index(3,modern(""),"")).entries.get("fc.test");
        Map<String,Object> snapshot=RomIndex.snapshot(item);
        assertEquals("fc.test",item.slug);assertEquals("测试.nes",snapshot.get("file"));assertEquals(4096L,snapshot.get("size"));
        assertEquals("未分类",item.content.categoryLabel());
        for(String field:new String[]{"desc","instructions","releaseNotes","tags","year","version","category"})assertFalse(field,snapshot.containsKey(field));
    }
    @Test public void snapshotsRetainAllTextAndStructuredInput() throws Exception {
        String fields=",\"desc\":\"简介\",\"instructions\":\"开始\\n规则\\t尾行\",\"releaseNotes\":\"修复\",\"version\":\"1.0.0\",\"category\":\"action\",\"tags\":[\"水墨\"],\"input\":{\"actions\":[\"confirm\"],\"labels\":{\"confirm\":\"跳跃\"},\"turbo\":{\"core\":[\"b\"]}}";
        RomEntry original=RomIndex.parse(index(3,modern(fields),"")).entries.get("fc.test");
        RomEntry restored=RomIndex.readEntry(MiniJson.parseObject(MiniJson.stringify(RomIndex.snapshot(original))),3,null,new ArrayList<>());
        assertEquals(original.content.toMap(),restored.content.toMap());assertEquals(original.inputJson,restored.inputJson);
        assertEquals("跳跃",restored.input.label("confirm",""));assertTrue(restored.input.turboCore().contains("b"));assertEquals("fc.test",restored.input.gameId());
    }
    @Test public void itemInputOverridesSourceDefaults() throws Exception {
        String defaults=",\"input\":{\"actions\":[\"secondary\"],\"labels\":{\"secondary\":\"射击\"}}";
        RomEntry own=RomIndex.parse(index(3,modern(",\"input\":{\"actions\":[\"confirm\"]}"),defaults)).entries.get("fc.test");
        assertTrue(own.input.hasAction("confirm"));assertFalse(own.input.hasAction("secondary"));
        assertTrue(RomIndex.parse(index(3,modern(""),defaults)).entries.get("fc.test").input.hasAction("secondary"));
    }
    @Test public void unsupportedPlatformsAndUnsafeFilesNeverReachNes() throws Exception {
        String good=modern(""),unsupported=good.replace("fc.test","fc.bad").replace("\"nes\"","\"gba\"");
        RomIndex parsed=RomIndex.parse(index(3,unsupported+","+good,""));assertEquals(1,parsed.entries.size());assertFalse(parsed.warnings.isEmpty());
        for(String bad:new String[]{unsupported,good.replace("测试.nes","../测试.nes"),good.replace("4096","0"),good.replace("\"EMU\"","\"DEX\"")}) {
            try{RomIndex.parse(index(3,bad,""));fail(bad);}catch(MiniJson.ParseException expected){ }
        }
    }
    @Test public void malformedEnvelopeCannotClearTheLastUsableCatalog() throws Exception {
        assertTrue(RomIndex.parse(index(3,"","")).entries.isEmpty());
        for(String bad:new String[]{index(2,"",""),index(3,"{}",""),index(3,"","").replace("[]","{}"),index(3,"","").replace("3,","3.1,"),"{}"}) {
            try{RomIndex.parse(bad);fail(bad);}catch(MiniJson.ParseException expected){ }
        }
    }
    @Test public void duplicatesKeepOneWholePreferredRow() throws Exception {
        RomIndex parsed=RomIndex.parse(index(3,modern(",\"instructions\":\"第一条\"")+","+modern(",\"desc\":\"第二条\""),""));
        assertEquals(1,parsed.entries.size());assertEquals("第一条",parsed.entries.get("fc.test").content.instructions);assertEquals("",parsed.entries.get("fc.test").content.desc);
    }
    @Test public void invalidOptionalFieldsDoNotBreakStartup() throws Exception {
        RomIndex parsed=RomIndex.parse(index(3,modern(",\"desc\":42,\"instructions\":{},\"releaseNotes\":false,\"tags\":42"),""));
        ContentInfo info=parsed.entries.get("fc.test").content;assertEquals("",info.desc);assertEquals("",info.instructions);assertTrue(info.tags.isEmpty());assertTrue(parsed.warnings.size()>=4);
    }
    @Test public void tagsDoNotChooseThePrimaryCategory() throws Exception {
        ContentInfo a=new ContentInfo(MiniJson.parseObject("{\"type\":\"game\",\"kind\":\"DEX\",\"category\":\"strategy\",\"tags\":[\" 国风 \",\"塔防\",\"国风\",\"\"]}"),null);
        assertEquals(Arrays.asList("国风","塔防"),a.tags);assertEquals("策略",a.categoryLabel());assertEquals("DEX",a.kind);
        ContentInfo unknown=new ContentInfo(MiniJson.parseObject("{\"category\":\"new-kind\"}"),null);assertEquals("new-kind",unknown.category);assertEquals("未分类",unknown.categoryLabel());
    }
    @Test public void appPackageReadsThreeSectionsWithoutChangingSdk() throws Exception {
        String json="{\"version\":2,\"items\":[{\"id\":\"tv.wanban.test\",\"name\":\"测试\",\"type\":\"game\",\"kind\":\"DEX\",\"version\":\"1.0.0\",\"entry\":\"tv.wanban.test.Game\",\"desc\":\"简介\",\"instructions\":\"操作\",\"releaseNotes\":\"更新\",\"category\":\"strategy\"}]}";
        SourceIndex.Item item=SourceIndex.parsePackageItem(json);assertEquals("简介",item.content.desc);assertEquals("操作",item.content.instructions);assertEquals("更新",item.content.releaseNotes);assertEquals(1,item.apiVersion);assertEquals("策略 · v1.0.0",item.label());
    }
    @Test public void helpPreservesLongPlainTextAndOnlyUsesDeclaredInput() {
        String longText="规则\n"+new String(new char[2500]).replace('\0','字');Map<String,Object> row=new HashMap<>();row.put("instructions",longText);ContentInfo info=new ContentInfo(row,null);
        assertEquals(longText,ContentHelp.text(info,null));InputSpec input=InputSpec.builder("test").actions("confirm").label("confirm","跳跃").build();
        String help=ContentHelp.text(info,input);assertTrue(help.startsWith("确认：跳跃"));assertTrue(help.endsWith(longText));assertFalse(input.hasAction("secondary"));
    }
    @Test public void allVisibleDetailSectionsAreReachableInEveryState() {
        int[][] dirs={{-1,0},{1,0},{0,-1},{0,1}};
        for(int mask=0;mask<32;mask++) {
            boolean intro=(mask&1)!=0,help=(mask&2)!=0,notes=(mask&4)!=0,remove=(mask&8)!=0,downloading=(mask&16)!=0;
            Set<Integer> seen=new HashSet<>();ArrayDeque<Integer> queue=new ArrayDeque<>();queue.add(DetailPage.CELL_PRIMARY);
            while(!queue.isEmpty()){int cell=queue.remove();if(!seen.add(cell))continue;for(int[] dir:dirs)queue.add(DetailPage.moveContentCell(cell,dir[0],dir[1],remove,!downloading,downloading,intro,help,notes));}
            for(int cell=0;cell<DetailPage.CELL_X.length;cell++)assertEquals("state="+mask+" cell="+cell,DetailPage.contentCellVisible(cell,remove,!downloading,downloading,intro,help,notes),seen.contains(cell));
        }
    }
    @Test public void pauseUsesAcceptedDirectionsAndHidesUnsupportedResume() {
        PauseDialog dialog=new PauseDialog();dialog.open();dialog.setPad(false,false,false,false);assertFalse(dialog.cellEnabled(PauseDialog.CELL_SAVE_EXIT));
        dialog.setResumeSupported(true);dialog.move(-1,0);assertEquals(PauseDialog.CELL_SAVE_EXIT,dialog.selected());dialog.move(0,-1);assertEquals(PauseDialog.CELL_SOUND,dialog.selected());
        dialog.move(1,0);assertEquals(PauseDialog.CELL_FRESH_EXIT,dialog.selected());dialog.move(0,1);assertEquals(PauseDialog.CELL_CONTINUE,dialog.selected());dialog.move(0,1);assertEquals(PauseDialog.CELL_PHONE_PAD,dialog.selected());
        dialog.move(0,1);assertTrue(dialog.musicBarFocused());dialog.move(0,-1);assertEquals(PauseDialog.CELL_PHONE_PAD,dialog.selected());dialog.select(PauseDialog.CELL_SAVE_EXIT);dialog.setResumeSupported(false);assertEquals(PauseDialog.CELL_CONTINUE,dialog.selected());
    }
    @Test public void helpDoesNotCollideWithPagedAppActions() {
        PauseDialog dialog=new PauseDialog();dialog.open();dialog.setHelpAvailable(true);PauseAction[] actions=new PauseAction[100];for(int i=0;i<actions.length;i++)actions[i]=new PauseAction("a"+i,"操作");
        dialog.setActions(actions,4);dialog.select(PauseDialog.HOST_HELP);assertEquals(PauseDialog.RESULT_HELP,dialog.activate());dialog.select(PauseDialog.APP_BASE+80);assertEquals("a80",dialog.actionId(dialog.activate()));assertTrue(dialog.cellEnabled(PauseDialog.HOST_HELP));dialog.select(PauseDialog.HOST_HELP);assertEquals(PauseDialog.RESULT_HELP,dialog.activate());
    }
    @Test public void canonicalCategoriesGroupWithoutUsingTags() {
        List<MarketLayout.Entry> rows=Arrays.asList(new MarketLayout.Entry("a","s","strategy",false),new MarketLayout.Entry("b","s","puzzle",false),new MarketLayout.Entry("c","s","unknown",false));
        assertEquals("策略:1,益智:1,未分类:1",MarketLayout.describe(MarketLayout.buildSingle(rows,"源",null,0)));
    }

    @Test public void turboOnlyLegacyDeclarationsKeepWorkingEmulatorButtons() throws Exception {
        RomEntry rom=RomIndex.parse(index(1,ITEM+"}",",\"input\":{\"turbo\":{\"core\":[\"b\"]}}")).entries.get("fc.test");
        tv.wanban.sdk.GameMetadata meta=new tv.wanban.sdk.GameMetadata("fc.test","fc","测试","测",7,0,0,null,
                tv.wanban.sdk.GameMetadata.pad(tv.wanban.sdk.GameMetadata.PAD_DPAD|tv.wanban.sdk.GameMetadata.PAD_CONFIRM,"A"));
        InputSpec input=RomIndex.runtimeInput(rom,meta);
        assertTrue(input.hasAction("confirm"));assertTrue(input.hasAction("move.up"));
        assertTrue(ContentHelp.text(rom.content,input).contains("确认：A"));
    }
}

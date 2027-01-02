package tv.wanban.core.settings;
import android.content.SharedPreferences;import java.lang.reflect.Proxy;import java.util.*;import org.junit.Test;
import static org.junit.Assert.*;
public class AppSoundsTest {
 SharedPreferences prefs(Map<String,Object> data){
  SharedPreferences.Editor editor=(SharedPreferences.Editor)Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{SharedPreferences.Editor.class},(o,m,args)->{
   if(m.getName().equals("putBoolean")){data.put((String)args[0],args[1]);return o;}
   if(m.getName().equals("commit"))return true;return null;
  });
  return (SharedPreferences)Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{SharedPreferences.class},(o,m,args)->{
   if(m.getName().equals("edit"))return editor;
   if(m.getName().equals("getBoolean"))return data.getOrDefault(args[0],args[1]);return null;
  });
 }
 @Test public void freshDefaultsAndLegacyMigrationPreservePriorAudibility(){
  Map<String,Object> map=new HashMap<>();SharedPreferences p=prefs(map);
  assertFalse(AppSounds.enabled(p,0));assertFalse(AppSounds.enabled(p,1));assertTrue(AppSounds.enabled(p,2));
  map.put("sound_on",true);assertTrue(AppSounds.enabled(p,0));assertTrue(AppSounds.enabled(p,1));
 }
 @Test public void changingOneCategoryDoesNotAlterOthersOrLegacyPreference(){
  Map<String,Object> map=new HashMap<>();map.put("sound_on",true);SharedPreferences p=prefs(map);
  AppSounds.set(p,0,false);assertFalse(AppSounds.enabled(p,0));assertTrue(AppSounds.enabled(p,1));assertTrue(AppSounds.enabled(p,2));
  AppSounds.set(p,2,false);assertFalse(AppSounds.enabled(p,2));assertTrue(AppSounds.enabled(p,1));assertEquals(true,map.get("sound_on"));
 }
 @Test public void soundRowsAreSeparateFromGeneralAndHaveSpecificLabels(){
  assertEquals(3,SettingsPage.homeRowCount(SettingsPage.CATEGORY_SOUND));assertEquals("应用声音",SettingsPage.categoryTitle(SettingsPage.CATEGORY_SOUND));
  for(int i=0;i<SettingsPage.HOME_ROW_COUNT;i++)assertFalse(SettingsPage.desc(i).contains("启动音效"));
  assertEquals("FC 游戏声音",AppSounds.TITLES[0]);assertEquals("H5 应用声音",AppSounds.TITLES[2]);
 }
}

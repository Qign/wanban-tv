package tv.wanban.service.apps;
import android.content.Context;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import tv.wanban.service.market.SourceIndex;
import tv.wanban.service.market.AtomicText;

/** Small offline fixture installed once, before the library reads its local records. */
public final class PlatformTestBundle {
    private PlatformTestBundle() { }
    public static void install(Context context) {
        String marker="platform-probe-0.1.0";
        android.content.SharedPreferences state=context.getSharedPreferences("platform_test_bundle",0);
        if(state.getBoolean(marker,false))return;
        File part=null;
        try {
            String manifest;
            try(InputStream in=context.getAssets().open("platform-test/index.json");
                ByteArrayOutputStream out=new ByteArrayOutputStream()) {
                byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);
                manifest=new String(out.toByteArray(),StandardCharsets.UTF_8);
            }
            SourceIndex.Item item=SourceIndex.parseSource(manifest,"platform-test").items.get(0);
            File record=DexInstaller.recordFile(context.getFilesDir(),item.id);
            if(!record.exists()) {
                part=new File(context.getCacheDir(),"platform-probe-0.1.0.wba");
                try(InputStream in=context.getAssets().open("platform-test/0.1.0.wba");
                    FileOutputStream out=new FileOutputStream(part)) {
                    byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);
                }
                DexInstaller.install(part,item,context.getFilesDir());
                if(!AtomicText.write(record,new AppInstallRecord(item.version,"","platform-test",System.currentTimeMillis()).toJson()))
                    throw new java.io.IOException("install record failed");
            }
            state.edit().putBoolean(marker,true).apply();
        } catch(Exception error) { Log.e("WanbanPlatformTest","Could not install diagnostic fixture",error); }
        finally {if(part!=null)part.delete();}
    }
}

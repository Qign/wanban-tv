package tv.wanban.arcade;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Test;

import tv.wanban.service.apps.DexInspector;
import tv.wanban.service.apps.DexInstaller;
import tv.wanban.service.market.SourceIndex;

import static org.junit.Assert.*;

/**
 * E-07 §五 bad-package matrix (the install-side rows that need no Android runtime):
 * zip-slip, zip-bomb guard, forbidden content, manifest/schema/id checks, sdk-bundled,
 * bad-entry, sha/size mismatch, plus the happy path leaving a read-only install.
 */
public class DexInstallerTest {
    private static final String ID = "tv.wanban.maze";
    private static final String VERSION = "0.1.0";
    private static final String ENTRY = "tv.wanban.apps.maze.MazeChaseApp";

    private File root;

    private File tempDir() throws Exception {
        if (root == null) {
            root = new File(System.getProperty("java.io.tmpdir"), "wanban-dex-" + System.nanoTime());
            assertTrue(root.mkdirs());
        }
        return root;
    }

    private static class Pkg {
        byte[] dex = TestDex.withClasses("Ltv/wanban/apps/maze/MazeChaseApp;");
        String manifestId = ID, manifestVersion = VERSION, manifestEntry = ENTRY;
        int manifestVersionField = 2;
        boolean includeManifest = true, includeDex = true;
        List<String[]> extra = new ArrayList<String[]>();

        byte[] zip() throws Exception {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ZipOutputStream zip = new ZipOutputStream(bytes);
            if (includeManifest) {
                String manifest = "{\"version\":" + manifestVersionField + ",\"items\":[{"
                        + "\"id\":\"" + manifestId + "\",\"name\":\"迷宫追逐\",\"type\":\"game\","
                        + "\"kind\":\"DEX\",\"version\":\"" + manifestVersion + "\","
                        + "\"entry\":\"" + manifestEntry + "\"}]}";
                put(zip, "manifest.json", manifest.getBytes(StandardCharsets.UTF_8));
            }
            if (includeDex) put(zip, "app.dex", dex);
            for (String[] row : extra) put(zip, row[0], row[1].getBytes(StandardCharsets.UTF_8));
            zip.close();
            return bytes.toByteArray();
        }
    }

    private static void put(ZipOutputStream zip, String name, byte[] data) throws Exception {
        ZipEntry entry = new ZipEntry(name);
        zip.putNextEntry(entry);
        zip.write(data);
        zip.closeEntry();
    }

    private static String sha(byte[] data) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest(data)) {
            hex.append(Character.forDigit((b >> 4) & 0xF, 16));
            hex.append(Character.forDigit(b & 0xF, 16));
        }
        return hex.toString();
    }

    private SourceIndex.Item item(byte[] pkg, long sizeOverride) throws Exception {
        String json = "{\"version\":2,\"repo\":\"https://raw.githubusercontent.com/Qign/wanban-apps/main/\","
                + "\"base\":\"apps/\",\"items\":[{\"id\":\"" + ID + "\",\"name\":\"迷宫追逐\","
                + "\"type\":\"game\",\"kind\":\"DEX\",\"version\":\"" + VERSION + "\","
                + "\"entry\":\"" + ENTRY + "\",\"file\":\"" + ID + "/" + VERSION + ".wba\","
                + "\"size\":" + (sizeOverride > 0 ? sizeOverride : pkg.length) + ","
                + "\"sha256\":\"" + sha(pkg) + "\"}]}";
        return SourceIndex.parseSource(json, "wanban-apps").items.get(0);
    }

    private File writePart(byte[] pkg) throws Exception {
        File part = new File(tempDir(), "part-" + System.nanoTime() + ".wba");
        FileOutputStream out = new FileOutputStream(part);
        out.write(pkg);
        out.close();
        return part;
    }

    private String installExpectingFailure(Pkg pkg) throws Exception {
        byte[] bytes = pkg.zip();
        File part = writePart(bytes);
        try {
            DexInstaller.install(part, item(bytes, -1), tempDir());
            fail("install should have been rejected");
            return "";
        } catch (DexInstaller.InstallException failure) {
            return failure.code;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
        }
    }

    @Test public void happyPathInstallsAndReadsBack() throws Exception {
        Pkg pkg = new Pkg();
        pkg.extra.add(new String[]{"assets/readme.txt", "hi"});
        byte[] bytes = pkg.zip();
        File part = writePart(bytes);
        File installed = DexInstaller.install(part, item(bytes, -1), tempDir());
        assertEquals(VERSION, installed.getName());
        assertEquals(ID, installed.getParentFile().getName());
        assertTrue(new File(installed, "app.dex").isFile());
        assertTrue(new File(installed, "manifest.json").isFile());
        assertTrue(DexInstaller.isInstalled(tempDir(), ID, VERSION));

        assertTrue(DexInstaller.deleteApp(tempDir(), ID));
        assertFalse(DexInstaller.isInstalled(tempDir(), ID, VERSION));
    }

    @Test public void matrixCodesMatchE07() throws Exception {
        Pkg wrongSize = new Pkg();
        byte[] bytes = wrongSize.zip();
        File part = writePart(bytes);
        try {
            DexInstaller.install(part, item(bytes, bytes.length + 5), tempDir());
            fail();
        } catch (DexInstaller.InstallException failure) {
            assertEquals("size-mismatch", failure.code);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
        }

        Pkg slip = new Pkg();
        slip.extra.add(new String[]{"../evil.txt", "x"});
        assertEquals("zip-slip", installExpectingFailure(slip));

        Pkg so = new Pkg();
        so.extra.add(new String[]{"assets/libfoo.so", "x"});
        assertEquals("bad-content", installExpectingFailure(so));

        Pkg extraDex = new Pkg();
        extraDex.extra.add(new String[]{"assets/classes2.dex", "x"});
        assertEquals("bad-content", installExpectingFailure(extraDex));

        Pkg noManifest = new Pkg();
        noManifest.includeManifest = false;
        assertEquals("bad-manifest", installExpectingFailure(noManifest));

        Pkg oldSchema = new Pkg();
        oldSchema.manifestVersionField = 1;
        assertEquals("bad-schema", installExpectingFailure(oldSchema));

        Pkg sdkBundled = new Pkg();
        sdkBundled.dex = TestDex.withClasses("Ltv/wanban/apps/maze/MazeChaseApp;", "Ltv/wanban/sdk/GameApp;");
        assertEquals("sdk-bundled", installExpectingFailure(sdkBundled));

        Pkg missingEntry = new Pkg();
        missingEntry.dex = TestDex.withClasses("Ltv/wanban/apps/maze/Other;");
        assertEquals("bad-entry", installExpectingFailure(missingEntry));

        Pkg mismatched = new Pkg();
        mismatched.manifestEntry = "tv.wanban.apps.maze.Other";
        assertEquals("bad-manifest", installExpectingFailure(mismatched));

        Pkg badDex = new Pkg();
        badDex.dex = "not a dex".getBytes(StandardCharsets.UTF_8);
        assertEquals("bad-dex", installExpectingFailure(badDex));
    }

    private String tamperSha() throws Exception {
        Pkg pkg = new Pkg();
        byte[] bytes = pkg.zip();
        File part = writePart(bytes);
        SourceIndex.Item good = item(bytes, -1);
        String json = "{\"version\":2,\"repo\":\"https://raw.githubusercontent.com/Qign/wanban-apps/main/\","
                + "\"base\":\"apps/\",\"items\":[{\"id\":\"" + ID + "\",\"name\":\"迷宫追逐\","
                + "\"type\":\"game\",\"kind\":\"DEX\",\"version\":\"" + VERSION + "\","
                + "\"entry\":\"" + ENTRY + "\",\"file\":\"" + ID + "/" + VERSION + ".wba\","
                + "\"size\":" + good.size + ",\"sha256\":\"" + sha("other".getBytes(StandardCharsets.UTF_8)) + "\"}]}";
        try {
            DexInstaller.install(part, SourceIndex.parseSource(json, "wanban-apps").items.get(0), tempDir());
            fail();
            return "";
        } catch (DexInstaller.InstallException failure) {
            return failure.code;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
        }
    }

    @Test public void nonZipIsRejectedAsBadZip() throws Exception {
        File part = new File(tempDir(), "notzip.wba");
        byte[] junk = "hello world, not a zip".getBytes(StandardCharsets.UTF_8);
        FileOutputStream out = new FileOutputStream(part);
        out.write(junk);
        out.close();
        String json = "{\"version\":2,\"repo\":\"https://raw.githubusercontent.com/Qign/wanban-apps/main/\","
                + "\"base\":\"apps/\",\"items\":[{\"id\":\"" + ID + "\",\"name\":\"迷宫追逐\","
                + "\"type\":\"game\",\"kind\":\"DEX\",\"version\":\"" + VERSION + "\","
                + "\"entry\":\"" + ENTRY + "\",\"file\":\"" + ID + "/" + VERSION + ".wba\","
                + "\"size\":" + junk.length + ",\"sha256\":\"" + sha(junk) + "\"}]}";
        try {
            DexInstaller.install(part, SourceIndex.parseSource(json, "wanban-apps").items.get(0), tempDir());
            fail();
        } catch (DexInstaller.InstallException failure) {
            assertEquals("bad-zip", failure.code);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
        }
    }

    @Test public void shaMismatchIsRejected() throws Exception {
        assertEquals("sha-mismatch", tamperSha());
    }

    @Test public void inspectorReadsClassDescriptors() throws Exception {
        List<String> classes = DexInspector.definedClasses(
                TestDex.withClasses("Ltv/wanban/apps/maze/MazeChaseApp;", "Ltv/wanban/apps/maze/MazeChaseGame;"));
        assertEquals(2, classes.size());
        assertEquals("Ltv/wanban/apps/maze/MazeChaseApp;", classes.get(0));
    }
    @org.junit.Test public void audioBank256AndEntryBoundary512Install() throws Exception {
        for(int count:new int[]{256,510}){
            Pkg pkg=new Pkg();for(int i=0;i<count;i++)pkg.extra.add(new String[]{"assets/audio/"+i+".wav","x"});
            byte[] bytes=pkg.zip();java.io.File installed=DexInstaller.install(writePart(bytes),item(bytes,-1),tempDir());
            assertTrue(new java.io.File(installed,"assets/audio/"+(count-1)+".wav").isFile());DexInstaller.deleteApp(tempDir(),ID);
        }
    }
    @org.junit.Test public void entry513StillFailsBeforeExtraction() throws Exception {
        Pkg pkg=new Pkg();for(int i=0;i<511;i++)pkg.extra.add(new String[]{"assets/audio/"+i+".wav","x"});
        assertEquals("zip-bomb",installExpectingFailure(pkg));
    }
}

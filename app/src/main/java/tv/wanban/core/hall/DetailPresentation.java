package tv.wanban.core.hall;

import java.util.*;
import tv.wanban.service.market.ContentInfo;

/** One snapshot determines labels and ordered semantic actions for drawing and input. */
final class DetailPresentation {
    static final int MORE = 9, RESTART = 10, CURRENT_NOTES = 11, SAVE_BACKUP = 12, GALLERY = 20;
    final ContentInfo info, installedInfo;
    final String title, currentVersion, targetVersion, error;
    final boolean installed, update, downloading, resumable, removable, help, intro;
    final int percent;
    final int releaseYear;
    boolean verifying, web, unavailable;
    long packageSize;
    String packageSizeText() {
        if(packageSize<=0)return "大小未知";
        double kb=packageSize/1024d;
        return kb<1024?String.format(java.util.Locale.US,"%.1f KB",kb):kb<1024*1024?String.format(java.util.Locale.US,"%.1f MB",kb/1024):String.format(java.util.Locale.US,"%.1f GB",kb/1024/1024);
    }
    DetailPresentation(String title, ContentInfo info, ContentInfo installedInfo, String current, String target, boolean installed,
                       boolean update, boolean downloading, int percent, boolean resumable,
                       boolean removable, boolean help, boolean intro, String error) {
        this(title, info, installedInfo, current, target, installed, update, downloading, percent, resumable, removable, help, intro, error, 0);
    }
    DetailPresentation(String title, ContentInfo info, ContentInfo installedInfo, String current, String target, boolean installed,
                       boolean update, boolean downloading, int percent, boolean resumable,
                       boolean removable, boolean help, boolean intro, String error, int releaseYear) {
        this.title = title; this.info = info; this.installedInfo = installedInfo; currentVersion = clean(current); targetVersion = clean(target);
        this.installed = installed; this.update = update; this.downloading = downloading;
        this.percent = Math.max(0, Math.min(100, percent)); this.resumable = resumable && installed;
        this.removable = removable; this.help = help; this.intro = intro; this.error = clean(error);
        this.releaseYear = releaseYear;
    }
    private static String clean(String value) { return value == null ? "" : value.trim(); }
    int[] actions(boolean more) {
        ArrayList<Integer> ids = new ArrayList<>();
        if(!unavailable)ids.add(DetailPage.CELL_PRIMARY);
        if (installed && (update || downloading) && !resumable && !verifying) ids.add(DetailPage.CELL_OPEN);
        ids.add(DetailPage.CELL_FAVORITE);
        if (help) ids.add(DetailPage.CELL_HELP);
        if (more) {
            if (!web && ("DEX".equals(info.kind) || "EMU".equals(info.kind))) ids.add(SAVE_BACKUP);
            if (resumable) ids.add(RESTART);
            if (resumable && update && !downloading) ids.add(DetailPage.CELL_OPEN);
            if (intro) ids.add(DetailPage.CELL_INFO);
            if (!info.releaseNotes.isEmpty()) ids.add(DetailPage.CELL_NOTES);
            if (installed && update && !installedInfo.releaseNotes.isEmpty()) ids.add(CURRENT_NOTES);
            if (downloading && !verifying) ids.add(DetailPage.CELL_CANCEL_DOWNLOAD);
            if (removable && !downloading) ids.add(DetailPage.CELL_REMOVE);
        } else if (hasMore()) ids.add(MORE);
        int[] result = new int[ids.size()];
        for (int i = 0; i < result.length; i++) result[i] = ids.get(i);
        return result;
    }
    boolean hasMore() { return !web && ("DEX".equals(info.kind) || "EMU".equals(info.kind)) || resumable || intro || !info.releaseNotes.isEmpty() || downloading || removable; }
    String label(int action, boolean favorite) {
        switch (action) {
            case DetailPage.CELL_PRIMARY:
                if (verifying) return "后台安装";
                if (resumable) return "继续游戏";
                if (downloading) return "后台下载";
                if(web&&!installed)return "添加到我的";
                if (!error.isEmpty()) return "重试获取";
                if (update) return "下载更新";
                if (!installed) return "下载并开始";
                return "app".equals(info.type) ? "打开应用" : "立即开始";
            case DetailPage.CELL_OPEN: return resumable ? "下载更新" : "进入旧版";
            case DetailPage.CELL_FAVORITE: return favorite ? "取消收藏" : "加入收藏";
            case DetailPage.CELL_HELP: return "操作说明";
            case DetailPage.CELL_INFO: return "完整简介";
            case DetailPage.CELL_NOTES: return "更新说明";
            case CURRENT_NOTES: return "已装版本说明";
            case SAVE_BACKUP: return "存档与备份";
            case DetailPage.CELL_REMOVE: return web?"从我的移除":"卸载";
            case DetailPage.CELL_CANCEL_DOWNLOAD: return "取消下载";
            case RESTART: return "重新开始";
            default: return "···";
        }
    }
    String breadcrumb() {
        String kind = "EMU".equals(info.kind) ? info.platformLabel() : "WEB".equals(info.kind) ? "网页应用" : "玩伴小应用";
        StringBuilder out = new StringBuilder(kind).append("  /  ").append(info.categoryLabel());
        for (int i = 0; i < Math.min(3, info.tags.size()); i++) out.append(" · ").append(info.tags.get(i));
        return out.toString();
    }
    String status() {
        if(unavailable)return "来源不可用，可取消收藏";
        if(web)return installed?"已添加 · 需要联网":"添加后可打开 · 需要联网";
        if(verifying)return "校验安装中，请稍候";
        if (resumable) return update ? "本局可继续 · 另有可用更新" : "上次那一局，还在等你";
        if (downloading) return "下载中 " + percent + "%";
        if (!error.isEmpty()) return error;
        if (update) return "已安装 " + currentVersion + "  →  可更新 " + targetVersion;
        return installed ? "已安装" : "尚未安装";
    }
}

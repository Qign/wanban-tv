package tv.wanban.service.pad;

import java.nio.charset.StandardCharsets;

/** Response-only compatibility for the known 1.0.1 plugin; stored plugin/hash remain intact. */
public final class PhonePadPage {
    private PhonePadPage() {}
    public static byte[] withPlayerSlot(byte[] page) {
        String html=new String(page,StandardCharsets.UTF_8);
        String old="setState(\"live\", \"已连接 · \" + (msg.slot || 1) + \"P\");";
        if(!html.contains(old))return page;
        String replacement="var player = typeof msg.slot === 'number' ? msg.slot : 1;"
                +"var playerLabel = player > 0 ? 'P' + player : '未分配';"
                +"var slotLabel = document.querySelector('#slot b');if(slotLabel)slotLabel.textContent=playerLabel;"
                +"var slotHint = document.querySelector('#slot i');if(slotHint)slotHint.textContent='电视设置';"
                +"setState('live', '已连接 · ' + playerLabel);";
        return html.replace(old,replacement).getBytes(StandardCharsets.UTF_8);
    }
}

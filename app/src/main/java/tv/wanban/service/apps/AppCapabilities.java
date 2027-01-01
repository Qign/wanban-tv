package tv.wanban.service.apps;

import tv.wanban.sdk.Capabilities;
import tv.wanban.service.market.SourceIndex;

/** Explicit inventory of implemented DEX services, separate from manifest declarations. */
final class AppCapabilities {
    private AppCapabilities() { }

    static boolean supports(String name, boolean toastAvailable) {
        if (name == null) return false;
        switch (name) {
            case Capabilities.INPUT_DPAD:
            case Capabilities.INPUT_SECOND:
            case Capabilities.BESTSCORE:
            case Capabilities.SAVE:
            case Capabilities.PAUSE:
            case Capabilities.AUDIO:
            case Capabilities.OVERLAY_PAD:
            case Capabilities.PAUSE_MENU:
            case Capabilities.NETWORK:
            case Capabilities.FILES:
            case Capabilities.PLAYERS:
            case Capabilities.DEVICE_INFO:
            case Capabilities.TASKS:
            case Capabilities.UI:
                return true;
            case Capabilities.TOAST:
                return toastAvailable;
            default:
                return false;
        }
    }

    static boolean canUse(SourceIndex.Item item, String name, boolean toastAvailable) {
        return item != null && supports(name, toastAvailable) && item.hasCapability(name);
    }
}

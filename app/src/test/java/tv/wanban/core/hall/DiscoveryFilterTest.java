package tv.wanban.core.hall;

import org.junit.Test;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.InputActions;
import tv.wanban.sdk.InputSpec;
import static org.junit.Assert.*;

public class DiscoveryFilterTest {
    private static boolean matches(int filter, InputSpec input) {
        return DiscoveryFilter.matches(filter, GameMetadata.DEV_REMOTE, false, null, input);
    }
    @Test public void remoteRequiresAllActionsToBeReachable() {
        InputSpec simple = InputSpec.builder("test").actions("move.left", "confirm").build();
        assertTrue(matches(DiscoveryFilter.REMOTE, simple));
        InputSpec secondary = simple.toBuilder().action("secondary").keymap("secondary", "keyboard:space", "gamepad:button_b").build();
        assertFalse(matches(DiscoveryFilter.REMOTE, secondary));
        assertTrue(matches(DiscoveryFilter.KEYBOARD, secondary));
        assertTrue(matches(DiscoveryFilter.GAMEPAD, secondary));
        assertFalse(DiscoveryFilter.matches(DiscoveryFilter.CURRENT, GameMetadata.DEV_REMOTE, false, null, secondary));
        assertTrue(DiscoveryFilter.matches(DiscoveryFilter.CURRENT, GameMetadata.DEV_GAMEPAD, false, null, secondary));
    }
    @Test public void currentDevicesReactToPhoneConnectionAndDeclaredButtons() {
        InputSpec input = InputSpec.builder("test").actions("confirm", "secondary")
                .keymap("secondary", "gamepad:button_b").buttons("a", "b").build();
        assertFalse(DiscoveryFilter.matches(DiscoveryFilter.CURRENT, 0, false, null, input));
        assertTrue(DiscoveryFilter.matches(DiscoveryFilter.CURRENT, 0, true, null, input));
        assertFalse(DiscoveryFilter.matches(DiscoveryFilter.CURRENT, 0, true, null, input.toBuilder().buttons("a").build()));
        assertFalse(DiscoveryFilter.matches(DiscoveryFilter.CURRENT, 0, true, null, input.toBuilder().pad("none").build()));
    }
    @Test public void pointerOnlyContentIsNotOfferedForRemoteOrGamepad() {
        InputSpec pointer = InputSpec.builder("test").actions(InputActions.POINTER_DOWN).pointer("tap").build();
        assertTrue(matches(DiscoveryFilter.MOUSE, pointer));
        assertFalse(matches(DiscoveryFilter.REMOTE, pointer));
        assertFalse(matches(DiscoveryFilter.GAMEPAD, pointer));
        assertFalse(matches(DiscoveryFilter.KEYBOARD, pointer));
    }
    @Test public void invalidOrConflictingBindingsDoNotProduceFalsePlayableBadges() {
        InputSpec input = InputSpec.builder("test").actions("confirm", "secondary")
                .keymap("secondary", "space", "gamepad:back", "keyboard:unknown_key").build();
        assertFalse(matches(DiscoveryFilter.KEYBOARD, input));
        assertFalse(matches(DiscoveryFilter.GAMEPAD, input));
        // Replacing every default confirm key with a different action makes confirm unreachable.
        InputSpec conflict = InputSpec.builder("test").actions("confirm", "secondary")
                .keymap("secondary", "gamepad:button_a", "gamepad:dpad_center").build();
        assertFalse(matches(DiscoveryFilter.GAMEPAD, conflict));
    }
    @Test public void fcTurboOnlyDeclarationUsesEmulatorDeviceSupport() {
        GameMetadata fc = new GameMetadata("fc.test", GameMetadata.KIND_FC, "测试", "测",
                GameMetadata.DEV_KEYBOARD | GameMetadata.DEV_GAMEPAD | GameMetadata.DEV_REMOTE,
                GameMetadata.LAYOUT_IMMERSIVE, GameMetadata.NEED_DPAD | GameMetadata.NEED_CONFIRM, null,
                GameMetadata.pad(GameMetadata.PAD_DPAD | GameMetadata.PAD_CONFIRM, "A"), "", true);
        InputSpec turboOnly = InputSpec.builder(fc.id).turboDefault("b").build();
        assertTrue(DiscoveryFilter.matches(DiscoveryFilter.REMOTE, 0, false, fc, turboOnly));
        assertTrue(DiscoveryFilter.matches(DiscoveryFilter.GAMEPAD, 0, false, fc, turboOnly));
        assertTrue(DiscoveryFilter.matches(DiscoveryFilter.KEYBOARD, 0, false, fc, turboOnly));
        assertTrue(DiscoveryFilter.matches(DiscoveryFilter.CURRENT, 0, true, fc, turboOnly));
        assertFalse(DiscoveryFilter.matches(DiscoveryFilter.MOUSE, 0, false, fc, turboOnly));
    }
    @Test public void allDoesNotHideContentWithUnknownCapabilities() {
        assertTrue(DiscoveryFilter.matches(DiscoveryFilter.ALL, 0, false, null, null));
        assertFalse(DiscoveryFilter.matches(DiscoveryFilter.CURRENT, 0, false, null, null));
        assertEquals(DiscoveryFilter.ALL, DiscoveryFilter.normalize(999));
    }
}

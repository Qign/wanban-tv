package tv.wanban.core.input;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
import tv.wanban.core.input.PlayerDeviceAssignments.Device;

public class PlayerDeviceAssignmentsTest {
    private Device d(int id,String key){return new Device(id,key,key,"手柄",true,true);}
    private PlayerDeviceAssignments model(){return new PlayerDeviceAssignments(Collections.emptyMap());}
    @Test public void swapPersistsAcrossConnectionIds(){
        PlayerDeviceAssignments a=model();a.refresh(Arrays.asList(d(10,"pad"),d(20,"phone")));
        assertEquals(1,a.playerFor(10));assertEquals(2,a.playerFor(20));assertTrue(a.assign(1,20));
        assertEquals(2,a.playerFor(10));assertEquals(1,a.playerFor(20));
        PlayerDeviceAssignments b=new PlayerDeviceAssignments(a.saved());b.refresh(Arrays.asList(d(99,"phone"),d(100,"pad")));
        assertEquals(1,b.playerFor(99));assertEquals(2,b.playerFor(100));
    }
    @Test public void hallAutomaticOrderGivesNewPhonePriorityOverAutomaticRemote(){
        PlayerDeviceAssignments a=model();a.refresh(Collections.singletonList(d(30,"remote")));
        a.refresh(Arrays.asList(d(20,"phone"),d(30,"remote")));
        assertEquals(1,a.playerFor(20));assertEquals(2,a.playerFor(30));
        a.assign(1,30);a.refresh(Arrays.asList(d(20,"phone"),d(30,"remote")));
        assertEquals(1,a.playerFor(30));assertEquals(2,a.playerFor(20));
    }
    @Test public void disconnectKeepsReservationWithoutShiftingSurvivor(){
        PlayerDeviceAssignments a=model();a.refresh(Arrays.asList(d(1,"a"),d(2,"b")));a.beginGame();
        a.refresh(Collections.singletonList(d(2,"b")));assertEquals(2,a.playerFor(2));assertEquals("a",a.slotTitle(1));assertFalse(a.connected(a.keyAt(1)));
        a.refresh(Arrays.asList(d(3,"a"),d(2,"b")));assertEquals(1,a.playerFor(3));assertEquals(2,a.playerFor(2));assertFalse(a.assign(1,2));
    }
    @Test public void loneDeviceTemporarilyUsesP1WithoutChangingRememberedP3(){
        PlayerDeviceAssignments a=model();a.refresh(Collections.singletonList(d(1,"remote")));a.assign(3,1);
        Map<String,String> saved=a.saved();assertEquals("3",saved.get("slot:remote"));assertEquals(1,a.playerFor(1));
        a.beginGame();a.refresh(Arrays.asList(d(1,"remote"),d(2,"pad")));assertEquals(1,a.playerFor(1));assertEquals(0,a.playerFor(2));
        a.endGame();assertEquals(3,a.playerFor(1));assertEquals(saved,a.saved());
    }
    @Test public void clearKeepsConnectionAndBlocksAutoReassignment(){
        PlayerDeviceAssignments a=model();a.refresh(Arrays.asList(d(1,"a"),d(2,"b")));a.clear(2);
        a.refresh(Arrays.asList(d(1,"a"),d(2,"b")));assertNotNull(a.device(2));assertEquals(0,a.playerFor(2));
        PlayerDeviceAssignments b=new PlayerDeviceAssignments(a.saved());b.refresh(Arrays.asList(d(3,"b"),d(4,"a")));assertEquals(0,b.playerFor(3));
    }
    @Test public void clearDoesNotMoveAnotherConnectedDeviceIntoTheVacancy(){
        PlayerDeviceAssignments a=model();List<Device> devices=Arrays.asList(d(1,"a"),d(2,"b"),d(3,"remote"));
        a.refresh(devices);a.clear(2);a.refresh(devices);
        assertEquals(0,a.playerFor(2));assertEquals(3,a.playerFor(3));assertNull(a.keyAt(2));
    }
    @Test public void rememberedReconnectWinsBeforeAutomaticAllocation(){
        PlayerDeviceAssignments a=model();a.refresh(Arrays.asList(d(1,"pad"),d(2,"phone")));a.assign(1,2);a.disconnect(2);
        a.refresh(Collections.singletonList(d(1,"pad")));a.restoreAutomatic(1);
        a.refresh(Collections.emptyList());a.refresh(Collections.singletonList(d(1,"pad")));
        a.refresh(Arrays.asList(d(1,"pad"),d(9,"phone")));
        assertEquals(1,a.playerFor(9));assertEquals(2,a.playerFor(1));
    }
    @Test public void restoreAutomaticWaitsForReconnect(){
        PlayerDeviceAssignments a=model();a.refresh(Collections.singletonList(d(1,"a")));a.assign(4,1);a.restoreAutomatic(1);
        assertEquals(4,a.assignedPlayer(1));assertFalse(a.saved().containsKey("slot:a"));a.refresh(Collections.emptyList());
        a.refresh(Collections.singletonList(d(2,"a")));assertEquals(1,a.assignedPlayer(2));
    }
    @Test public void hallOnlyAndAmbiguousDevicesAreConservative(){
        PlayerDeviceAssignments a=model();a.refresh(Arrays.asList(new Device(3,"k","键鼠","大厅",false,true),new Device(4,"connection:4","手柄","手柄",true,false)));
        assertEquals(0,a.playerFor(3));assertFalse(a.assign(2,3));a.assign(2,4);assertTrue(a.saved().isEmpty());
    }
    @Test public void explicitDisconnectReleasesActivityAndManualMemorySurvives(){
        PlayerDeviceAssignments a=model();a.refresh(Arrays.asList(d(1,"a"),d(2,"b")));a.assign(1,2);a.assign(2,2);a.disconnect(2);
        assertNull(a.keyAt(2));a.refresh(Arrays.asList(d(1,"a"),d(9,"b")));assertEquals(2,a.playerFor(9));
    }
    @Test public void invalidAndCorruptPreferencesCannotShareAPort(){
        Map<String,String> saved=new LinkedHashMap<>();saved.put("slot:a","1");saved.put("slot:b","1");saved.put("slot:c","bad");
        PlayerDeviceAssignments a=new PlayerDeviceAssignments(saved);a.refresh(Arrays.asList(d(1,"a"),d(2,"b")));
        assertEquals(1,a.playerFor(1));assertEquals(0,a.playerFor(2));assertFalse(a.assign(5,1));assertFalse(a.assign(2,99));
    }
}

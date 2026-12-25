package com.netra.tools;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MediaAndSystemToolTest {

    private List<Integer> sentKeys;
    private MediaAndSystemTool mediaTool;

    @BeforeEach
    void setUp() {
        sentKeys = new ArrayList<>();
        mediaTool = new MediaAndSystemTool(sentKeys::add);
    }

    @Test
    void testControlMediaDispatchesVirtualMediaKeys() {
        assertTrue(mediaTool.controlMedia("pause").startsWith("Successfully"));
        assertTrue(mediaTool.controlMedia("next").startsWith("Successfully"));
        assertTrue(mediaTool.controlMedia("previous").startsWith("Successfully"));
        assertTrue(mediaTool.controlMedia("stop").startsWith("Successfully"));

        assertEquals(List.of(
                MediaAndSystemTool.VK_MEDIA_PLAY_PAUSE,
                MediaAndSystemTool.VK_MEDIA_NEXT_TRACK,
                MediaAndSystemTool.VK_MEDIA_PREV_TRACK,
                MediaAndSystemTool.VK_MEDIA_STOP
        ), sentKeys);

        assertTrue(mediaTool.controlMedia("invalid_cmd").startsWith("Error:"));
    }

    @Test
    void testControlVolumeDispatchesStepsAndMute() {
        String upRes = mediaTool.controlVolume("up", 2);
        String muteRes = mediaTool.controlVolume("mute", null);

        assertTrue(upRes.contains("2 steps"));
        assertTrue(muteRes.startsWith("Successfully"));
        assertEquals(List.of(
                MediaAndSystemTool.VK_VOLUME_UP,
                MediaAndSystemTool.VK_VOLUME_UP,
                MediaAndSystemTool.VK_VOLUME_MUTE
        ), sentKeys);

        assertTrue(mediaTool.controlVolume("sideways", 1).startsWith("Error:"));
    }

    @Test
    void testGetSystemStatusReturnsCpuAndMemoryMetrics() {
        String status = mediaTool.getSystemStatus();
        assertNotNull(status);
        assertTrue(status.contains("CPU load:"));
        assertTrue(status.contains("Memory used:"));
    }
}

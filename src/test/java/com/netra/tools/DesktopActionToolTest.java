package com.netra.tools;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DesktopActionToolTest {

    private DesktopActionTool desktopActionTool;
    private List<String> openedUrls;
    private String mockYoutubeHtml;

    @BeforeEach
    void setUp() {
        openedUrls = new ArrayList<>();
        mockYoutubeHtml = "{\"videoId\":\"9d3SeQviWkI\"}";
        desktopActionTool = new DesktopActionTool(
                url -> {
                    openedUrls.add(url);
                    return "Opened " + url;
                },
                searchUrl -> mockYoutubeHtml
        );
    }

    @Test
    void testPlayOnYouTubeExtractsVideoIdAndOpensAutoplayWatchUrl() {
        String result = desktopActionTool.playOnYouTube("play lofi beats on youtube");

        assertEquals(1, openedUrls.size());
        assertEquals("https://www.youtube.com/watch?v=9d3SeQviWkI&autoplay=1", openedUrls.get(0));
        assertEquals("Successfully opened and playing: lofi beats (Video ID: 9d3SeQviWkI)", result);
    }

    @Test
    void testPlayOnYouTubeFallsBackToSearchUrlWhenNoVideoIdFound() {
        mockYoutubeHtml = "<html><body>no video ids here</body></html>";

        String result = desktopActionTool.playOnYouTube("rare query");

        assertEquals(1, openedUrls.size());
        assertEquals("https://www.youtube.com/results?search_query=rare+query", openedUrls.get(0));
        assertTrue(result.contains("no direct video ID matched"));
    }

    @Test
    void testLaunchAppRoutesYouTubeAndGoogleSearchQueries() {
        String ytResult = desktopActionTool.launchApp("play intermission on youtube");
        assertEquals("https://www.youtube.com/watch?v=9d3SeQviWkI&autoplay=1", openedUrls.get(0));
        assertTrue(ytResult.contains("Video ID: 9d3SeQviWkI"));

        String googleResult = desktopActionTool.launchApp("search for java 21 on google");
        assertEquals("https://www.google.com/search?q=java+21", openedUrls.get(1));
        assertTrue(googleResult.contains("java 21"));
    }

    @Test
    void testOpenUrlNormalizesSchemeAndThrottlesImmediateDuplicate() {
        String first = desktopActionTool.openUrl("example.com");
        String second = desktopActionTool.openUrl("https://example.com");

        assertEquals(1, openedUrls.size(), "Immediate duplicate URL should be throttled");
        assertEquals("https://example.com", first.replace("Opened ", ""));
        assertTrue(second.startsWith("Already opened"));
    }

    @Test
    void testLaunchAppWithUnknownAppReturnsError() {
        String result = desktopActionTool.launchApp("unknown-nonexistent-app-12345");
        assertNotNull(result);
        assertTrue(result.startsWith("Error:"), "Unlaunchable app should return an explicit Error status");
    }

    @Test
    void testOpenFolderRejectsNonexistentPath() {
        String result = desktopActionTool.openFolder("Z:\\nonexistent_netra_folder_99999");
        assertTrue(result.startsWith("Error:"));
    }

    @Test
    void testMinimizeAndCloseUnknownWindowReturnCleanError() {
        String minResult = desktopActionTool.minimizeWindow("nonexistent-window-xyz-99999");
        assertTrue(minResult.startsWith("Error:"));

        String closeResult = desktopActionTool.closeApp("nonexistent-window-xyz-99999");
        assertTrue(closeResult.startsWith("Error:"));
    }

    @Test
    void testTypeTextSafelyAbortsWhenTargetWindowNotFocused() {
        String result = desktopActionTool.typeTextSafely("nonexistent-target-window-99999", "hello");
        assertTrue(result.startsWith("Error:"), "Typing must abort when target window focus cannot be verified");
    }

    @Test
    void testGetCurrentDateTimeReturnsFormattedString() {
        String now = desktopActionTool.getCurrentDateTime();
        assertTrue(now.startsWith("Current local date and time:"));
    }
}

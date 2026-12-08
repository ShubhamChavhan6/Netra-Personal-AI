package com.netra.tools;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class DesktopActionToolTest {

    private DesktopActionTool desktopActionTool;
    private AtomicReference<String> capturedUrl;

    @BeforeEach
    void setUp() {
        capturedUrl = new AtomicReference<>();
        desktopActionTool = new DesktopActionTool(url -> {
            capturedUrl.set(url);
            return "Opened " + url;
        });
    }

    @Test
    void testLaunchAppWithUnknownAppReturnsWarning() {
        String result = desktopActionTool.launchApp("unknown-nonexistent-app-12345");
        assertNotNull(result);
        assertTrue(result.contains("is not in NETRA's application registry"),
                "Should notify user that application is not in registry");
    }

    @Test
    void testOpenUrlNormalizesScheme() {
        String result = desktopActionTool.openUrl("example.com");
        assertEquals("https://example.com", capturedUrl.get());
        assertEquals("Opened https://example.com", result);
    }

    @Test
    void testLaunchAppSupportsYouTubeAndGoogleSearchQueries() {
        String ytResult = desktopActionTool.launchApp("play lofi beats on youtube");
        assertEquals("https://www.youtube.com/results?search_query=lofi+beats", capturedUrl.get());
        assertTrue(ytResult.contains("lofi beats"));

        String googleResult = desktopActionTool.launchApp("search for java 21 on google");
        assertEquals("https://www.google.com/search?q=java+21", capturedUrl.get());
        assertTrue(googleResult.contains("java 21"));
    }

    @Test
    void testMinimizeUnknownWindowDoesNotThrow() {
        String result = desktopActionTool.minimizeWindow("nonexistent-window-xyz-99999");
        assertNotNull(result);
        assertTrue(result.contains("nonexistent-window-xyz-99999") || result.contains("minimize"),
                "Should handle non-matching window names gracefully");
    }
}

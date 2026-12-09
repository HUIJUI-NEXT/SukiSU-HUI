package com.tungsten.fcl.ui.main.hex;

import static org.junit.Assert.*;

import org.junit.Test;

/** Deterministic LAN advertisement and TCP baseline calculations, independent of real network state. */
public class NetworkCoreTest {

    @Test public void parsesLanPortAndUsesPacketSender() {
        LanScanner.LanServer server = LanScanner.parseAdvertisement(
                "[MOTD]§aHCL Pro[/MOTD][AD]25565[/AD]", "192.168.1.3");
        assertNotNull(server);
        assertEquals("192.168.1.3:25565", server.address());
        assertEquals("HCL Pro", server.motd);
    }

    @Test public void acceptsEmptyLanDescription() {
        assertNotNull(LanScanner.parseAdvertisement("[MOTD][/MOTD][AD]25565[/AD]", "::1"));
    }

    @Test public void rejectsMalformedLanPortsAndTagOrder() {
        for (String text : new String[]{
                "[MOTD]x[/MOTD][AD]0[/AD]", "[MOTD]x[/MOTD][AD]65536[/AD]",
                "[MOTD]x[/MOTD][AD]-1[/AD]", "[MOTD]x[/MOTD][AD]abc[/AD]",
                "[AD]25565[/AD][MOTD]x[/MOTD]", "[MOTD]x[/MOTD][AD]25565",
                "[MOTD]x[/MOTD][AD][/AD]"}) {
            assertNull(text, LanScanner.parseAdvertisement(text, "127.0.0.1"));
        }
    }

    @Test public void computesTcpStatisticsFromSuccessfulSamples() {
        NetBaseline.Result result = NetBaseline.summarizeSamples(new long[]{10, 20, -1, 30, 40}, 123);
        assertTrue(result.ok);
        assertEquals(5, result.attempts);
        assertEquals(4, result.success);
        assertEquals(20, result.lossPercent);
        assertEquals(10, result.minMs);
        assertEquals(25, result.avgMs);
        assertEquals(40, result.maxMs);
        assertEquals(10, result.jitterMs);
        assertEquals(123, result.measuredAt);
    }

    @Test public void oneSuccessfulSampleHasUnknownJitter() {
        NetBaseline.Result result = NetBaseline.summarizeSamples(new long[]{-1, 15, -1}, 1);
        assertTrue(result.ok);
        assertEquals(-1, result.jitterMs);
        assertEquals(67, result.lossPercent);
        assertTrue(result.summary().contains("--"));
    }

    @Test public void failedSamplesCannotReportZeroLatency() {
        NetBaseline.Result result = NetBaseline.summarizeSamples(new long[]{-1, -1, -1}, 1);
        assertFalse(result.ok);
        assertEquals(100, result.lossPercent);
        assertEquals(-1, result.minMs);
        assertEquals(-1, result.avgMs);
        assertEquals(-1, result.maxMs);
        assertEquals(-1, result.jitterMs);
    }

    @Test public void interruptedEmptyMeasurementIsExplicitFailure() {
        NetBaseline.Result result = NetBaseline.summarizeSamples(new long[0], 1);
        assertFalse(result.ok);
        assertEquals(0, result.attempts);
        assertEquals(100, result.lossPercent);
    }

    @Test public void equalSamplesHaveZeroJitter() {
        NetBaseline.Result result = NetBaseline.summarizeSamples(new long[]{12, 12, 12}, 1);
        assertEquals(0, result.jitterMs);
    }
}

package com.huijui.hcl.launch;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class GameFrameTargetTest {
    @Test
    public void nominalRatesComeFromTheDisplayRatherThanADeviceList() {
        assertEquals(60, GameFrameTarget.normalize(59.94f));
        assertEquals(75, GameFrameTarget.normalize(75f));
        assertEquals(90, GameFrameTarget.normalize(89.99f));
        assertEquals(120, GameFrameTarget.normalize(119.88f));
        assertEquals(144, GameFrameTarget.normalize(143.9f));
        assertEquals(165, GameFrameTarget.normalize(164.9f));
        assertEquals(185, GameFrameTarget.normalize(184.9f));
        assertEquals(240, GameFrameTarget.normalize(239.76f));
    }

    @Test
    public void invalidReportsFallBackAndVanillaFrameCapIsRespected() {
        assertEquals(60, GameFrameTarget.detect(null));
        assertEquals(60, GameFrameTarget.normalize(Float.NaN));
        assertEquals(60, GameFrameTarget.normalize(Float.POSITIVE_INFINITY));
        assertEquals(60, GameFrameTarget.normalize(0));
        assertEquals(60, GameFrameTarget.normalize(-120));
        assertEquals(260, GameFrameTarget.normalize(360));
    }
}

package com.tungsten.fcl.game;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class JarExecutorJavaVersionTest {
    @Test
    public void jarClassFilesTargetingJava11UseTheBundledJava11() {
        for (int target : new int[]{9, 10, 11}) {
            assertEquals("Java target " + target, 11, JarExecutorHelper.getNearestJavaVersion(target));
        }
    }

    @Test
    public void otherJarTargetsKeepTheirSmallestSufficientBundledRuntime() {
        assertEquals(8, JarExecutorHelper.getNearestJavaVersion(-1));
        assertEquals(8, JarExecutorHelper.getNearestJavaVersion(8));
        assertEquals(17, JarExecutorHelper.getNearestJavaVersion(12));
        assertEquals(17, JarExecutorHelper.getNearestJavaVersion(16));
        assertEquals(17, JarExecutorHelper.getNearestJavaVersion(17));
        assertEquals(21, JarExecutorHelper.getNearestJavaVersion(18));
        assertEquals(21, JarExecutorHelper.getNearestJavaVersion(21));
        assertEquals(25, JarExecutorHelper.getNearestJavaVersion(22));
        assertEquals(25, JarExecutorHelper.getNearestJavaVersion(25));
    }
}

package com.n2k02.pbar

import org.junit.Assert.*
import org.junit.Test

class OverlayFramePlannerTest {
    private val playing=OverlayFramePlanner.MEDIA or OverlayFramePlanner.PLAYING or OverlayFramePlanner.SIGNAL or OverlayFramePlanner.ANIMATION
    @Test fun nativeAndKotlinAgreeAcrossCompleteSceneTraces() {
        if(java.lang.Boolean.getBoolean("n2k02.native.required"))assertTrue(NativeApp.AVAILABLE)
        val rng=java.util.Random(42)
        repeat(20000) {
            val flags=rng.nextInt(128) or OverlayFramePlanner.thermalFlags(rng.nextInt(7)); val now=rng.nextInt(100000).toLong();val demo=rng.nextInt(10000).toLong();val progress=rng.nextInt(300)-100
            val remaining=rng.nextInt(100000).toLong();val timer=rng.nextInt(100000).toLong();val ta=rng.nextInt(100000).toLong()
            val pos=rng.nextInt(100000).toLong();val dur=rng.nextInt(100000).toLong();val anchor=rng.nextInt(100000).toLong()
            val speed=if(it%40==0) Float.NaN else rng.nextFloat()*12f-6f;val correction=rng.nextFloat()*3000f-1500f;val ca=rng.nextInt(100000).toLong();val px=rng.nextInt(2000)
            assertEquals(OverlayFramePlanner.plan(flags,now,demo,progress,remaining,timer,ta,pos,dur,anchor,speed,correction,ca,px,false),
                OverlayFramePlanner.plan(flags,now,demo,progress,remaining,timer,ta,pos,dur,anchor,speed,correction,ca,px))
        }
    }
    @Test fun thermalPacingUsesOnlyValidStatusesAndKeepsStoppedFramesIdle() {
        for (status in -1..7) {
            val flags = OverlayFramePlanner.thermalFlags(status)
            val expected = listOf(33L,33L,66L,125L,500L,500L,500L).getOrNull(status) ?: 33L
            for (native in listOf(false, true)) {
                fun delay(scene: Int) = OverlayFramePlanner.delay(OverlayFramePlanner.plan(
                    flags or scene,1,0,0,0,0,0,500,1000,1,1f,0f,0,1080,native))
                assertEquals(expected, delay(playing))
                assertNull(delay(playing and OverlayFramePlanner.ANIMATION.inv()))
            }
        }
    }
    @Test fun realEndpointsScreenOffAndTimeRollbackStopOrBoundNextFrame() {
        fun run(flags:Int=playing,now:Long=1000,pos:Long=1000,speed:Float=1f,anchor:Long=0)=OverlayFramePlanner.plan(flags,now,0,0,0,0,0,pos,1000,anchor,speed,0f,0,1080)
        assertEquals(100f,OverlayFramePlanner.progress(run()),0f)
        assertNull(OverlayFramePlanner.delay(run()))
        assertNull(OverlayFramePlanner.delay(run(pos=0,speed=-1f)))
        assertNull(OverlayFramePlanner.delay(run(playing and OverlayFramePlanner.ANIMATION.inv(),pos=0,now=0)))
        assertEquals(50f,OverlayFramePlanner.progress(run(now=1,pos=500,anchor=2)),0f)
        assertEquals(33L,OverlayFramePlanner.delay(run(now=1,pos=500,anchor=2)))
    }
}

package com.touchpanda.pro.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class CoreTest {
    private val engine = TouchEngine()
    private val mapper = InputMapper(engine)
    private val profile = Profile.default("p", "Test")

    init { mapper.configure(profile, 2000, 1000, 2f) }

    private fun frame() = engine.nextFrame().associateBy { it.id }

    @Test fun holdButtonStaysDownThenLifts() {
        assertTrue(mapper.keyDown(MouseKeys.LEFT))
        val first = frame().getValue("fire")
        assertTrue(first.isNew && first.willContinue)
        assertEquals(1720f, first.fromX, 0.5f)
        val second = frame().getValue("fire")
        assertFalse(second.isNew)
        assertEquals(first.toX, second.fromX, 0f)
        mapper.keyUp(MouseKeys.LEFT)
        assertFalse(frame().getValue("fire").willContinue)
        assertTrue(engine.isIdle)
    }

    @Test fun quickTapStillTouchesOnce() {
        mapper.keyDown(62)
        mapper.keyUp(62)
        val stroke = frame().getValue("jump")
        assertTrue(stroke.isNew)
        assertFalse(stroke.willContinue)
        assertTrue(engine.isIdle)
    }

    @Test fun diagonalJoystickIsClampedToRadius() {
        mapper.keyDown(51)
        mapper.keyDown(32)
        val s = frame().getValue("move")
        assertEquals(150f, hypot(s.toX - s.fromX, s.toY - s.fromY), 0.5f)
        assertTrue(s.toX > s.fromX && s.toY < s.fromY)
    }

    @Test fun moveAndFireAtTheSameTime() {
        mapper.keyDown(51)
        frame()
        mapper.keyDown(MouseKeys.LEFT)
        val f = frame()
        assertFalse(f.getValue("move").isNew)
        assertTrue(f.getValue("fire").isNew)
    }

    @Test fun stickInsideDeadZoneDoesNothing() {
        mapper.sticks(0.1f, 0f, 0f, 0f)
        assertTrue(engine.isIdle)
        mapper.sticks(1f, 0f, 0f, 0f)
        assertTrue(engine.isDown("move"))
        mapper.sticks(0f, 0f, 0f, 0f)
        assertFalse(engine.isDown("move"))
    }

    @Test fun toggleLatches() {
        profile.controls.first { it.id == "fire" }.mode = PressMode.TOGGLE
        mapper.keyDown(MouseKeys.LEFT); mapper.keyUp(MouseKeys.LEFT)
        assertTrue(engine.isDown("fire"))
        frame()
        mapper.keyDown(MouseKeys.LEFT)
        assertFalse(engine.isDown("fire"))
    }

    @Test fun lookRecentresAtEdgeAndLiftsWhenIdle() {
        mapper.mouseMove(150f, 0f, 0)
        frame()
        mapper.mouseMove(150f, 0f, 10)
        assertFalse(frame().getValue("look").willContinue)
        assertTrue(frame().getValue("look").isNew)
        mapper.tick(500, 16)
        assertFalse(engine.isDown("look"))
    }

    @Test fun cancelledGestureRestartsHeldFingersOnly() {
        mapper.keyDown(MouseKeys.LEFT)
        frame()
        engine.onCancelled()
        assertTrue(frame().getValue("fire").isNew)
        mapper.reset()
        engine.onCancelled()
        assertTrue(engine.isIdle)
    }

    @Test fun unboundKeysPassThrough() {
        assertFalse(mapper.keyDown(4))
        assertTrue(engine.isIdle)
    }

    @Test fun orientationsKeepSeparatePositions() {
        val c = profile.controls.first { it.id == "fire" }
        c.moveTo(500f, 1000f, 1000, 2000)
        assertEquals(0.5f, c.px, 0.001f)
        assertEquals(0.86f, c.lx, 0.001f)
    }
}

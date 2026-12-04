package com.saudiplate.sdk

import org.junit.Assert.assertEquals
import org.junit.Test

class NmsTest {
    private fun box(x1: Float, y1: Float, x2: Float, y2: Float, score: Float, id: Int = 0) =
        Box(x1, y1, x2, y2, score, id, id.toString())

    @Test
    fun suppressesSameClassOverlap() {
        val boxes = listOf(
            box(0f, 0f, 100f, 100f, 0.9f),
            box(5f, 5f, 100f, 100f, 0.8f),
            box(200f, 200f, 300f, 300f, 0.7f),
        )
        val kept = Nms.nms(boxes, 0.5f)
        assertEquals(2, kept.size)
        assertEquals(0.9f, kept[0].score, 0.0001f)
        assertEquals(0.7f, kept[1].score, 0.0001f)
    }

    @Test
    fun keepsDifferentClassesEvenWhenTheyOverlap() {
        val boxes = listOf(
            box(0f, 0f, 100f, 100f, 0.9f, 1),
            box(0f, 0f, 100f, 100f, 0.8f, 2),
        )
        val kept = Nms.nms(boxes, 0.5f)
        assertEquals(2, kept.size)
    }

    @Test
    fun respectsMaxBoxesByScore() {
        val boxes = (1..5).map { box(it * 100f, 0f, it * 100f + 50f, 50f, it / 10f) }
        val kept = Nms.nms(boxes, 0.5f, maxBoxes = 2)
        assertEquals(2, kept.size)
        assertEquals(0.5f, kept[0].score, 0.0001f)
        assertEquals(0.4f, kept[1].score, 0.0001f)
    }

    @Test
    fun iouIsZeroForDisjointBoxesAndOneForIdenticalBoxes() {
        val a = box(0f, 0f, 10f, 10f, 1f)
        val b = box(20f, 20f, 30f, 30f, 1f)
        assertEquals(0f, Nms.iou(a, b), 0.0001f)
        assertEquals(1f, Nms.iou(a, a), 0.0001f)
    }
}

package com.chesscoach

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ScrollView

/** Window dimensions, independent of the captured image size. */
internal data class CalibrationViewport(val previewWidth: Int, val previewHeight: Int) {
    companion object {
        fun fit(width: Int, height: Int, controlsWidth: Int): CalibrationViewport {
            // A side panel leaves the upper mobile shop and all board rows accessible.
            return if (width > height) {
                CalibrationViewport(width - minOf(width / 3, controlsWidth), height)
            } else {
                CalibrationViewport(width, height / 2)
            }
        }
    }
}

/** The first child is the preview. Touch events remain local to its fitted image. */
internal class CalibrationWindow(context: Context) : FrameLayout(context) {
    fun addControls(panel: View) {
        check(childCount == 1)
        addView(ScrollView(context).apply {
            addView(panel, LayoutParams(-1, -2))
        }, LayoutParams(-1, -1))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val viewport = CalibrationViewport.fit(w, h, (270 * resources.displayMetrics.density).toInt())
        (getChildAt(0).layoutParams as LayoutParams).apply {
            width = viewport.previewWidth
            height = viewport.previewHeight
            gravity = Gravity.TOP or Gravity.START
        }
        (getChildAt(1).layoutParams as LayoutParams).apply {
            width = if (w > h) w - viewport.previewWidth else w
            height = if (w > h) h else h - viewport.previewHeight
            gravity = Gravity.BOTTOM or Gravity.END
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

package com.ramanacr.parallaxdepth

import android.content.Context
import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import java.util.concurrent.Executor

/**
 * Finds the main subject of a photo. This is the Google Play version, with ML Kit subject
 * segmentation; the F-Droid version (src/fdroid) has the same members and uses only free software.
 */
@Suppress("UNUSED_PARAMETER") // The F-Droid version needs the context.
class SubjectFinder(context: Context) {

    /**
     * Calls [done] on [executor] with a picture whose alpha is the subject (null when there is
     * none), or with the error that stopped it.
     */
    fun find(photo: Bitmap, executor: Executor, done: (Bitmap?, Exception?) -> Unit) {
        val segmenter = SubjectSegmentation.getClient(
            SubjectSegmenterOptions.Builder().enableForegroundBitmap().build()
        )
        segmenter.process(InputImage.fromBitmap(photo, 0))
            .addOnSuccessListener(executor) { done(it.foregroundBitmap, null) }
            .addOnFailureListener(executor) { done(null, it) }
            .addOnCompleteListener(executor) { segmenter.close() }
    }

    companion object {
        /** Usually the model is still downloading on first use. */
        const val FAILED_NOTE =
            "Couldn't find the subject yet (the model may still be downloading). Showing the clock on top; try again in a minute."
        const val LICENCE = "ML Kit subject segmentation: Google APIs Terms of Service."
    }
}

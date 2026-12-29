package app.solar.wear

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.SmallImage
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import androidx.wear.watchface.complications.data.SmallImageType
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService

/**
 * Solar watch face complication — SHORT_TEXT ("Solar" + monochrome Solar head) and SMALL_IMAGE
 * (Solar badge). Tapping it launches Solar Voice directly.
 */
class SolarComplicationService : SuspendingComplicationDataSourceService() {

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? =
        buildData(request.complicationType)

    override fun getPreviewData(type: ComplicationType): ComplicationData? = buildData(type)

    private fun buildData(type: ComplicationType): ComplicationData? {
        val tap = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_SOLAR_ACTION, MainActivity.ACTION_VOICE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                PlainComplicationText.Builder("Solar").build(),
                PlainComplicationText.Builder(getString(R.string.complication_desc)).build()
            )
                .setTitle(PlainComplicationText.Builder(getString(R.string.tile_ask)).build())
                .setMonochromaticImage(
                    MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.ic_launcher_monochrome)).build()
                )
                .setTapAction(tap)
                .build()

            ComplicationType.SMALL_IMAGE -> SmallImageComplicationData.Builder(
                SmallImage.Builder(
                    Icon.createWithResource(this, R.drawable.ic_complication_solar),
                    SmallImageType.PHOTO
                ).build(),
                PlainComplicationText.Builder(getString(R.string.complication_desc)).build()
            )
                .setTapAction(tap)
                .build()

            else -> null
        }
    }
}

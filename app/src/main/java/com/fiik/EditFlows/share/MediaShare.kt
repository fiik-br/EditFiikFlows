package com.fiik.EditFlows.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.fiik.EditFlows.R

/** Monta o compartilhamento de mídia exportada (imagem ou vídeo) via ACTION_SEND. */
object MediaShare {
    fun sendIntent(uri: Uri, mimeType: String): Intent {
        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("mídia exportada", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun chooser(context: Context, uri: Uri, mimeType: String): Intent {
        return Intent.createChooser(
            sendIntent(uri, mimeType),
            context.getString(R.string.share_chooser_title)
        ).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}

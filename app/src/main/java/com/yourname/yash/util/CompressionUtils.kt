package com.yourname.yash.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream

object CompressionUtils {

    fun getOriginalImage(context: Context, uri: Uri): File? {
        return copyToCache(context, uri, "YASH_ORIG_")
    }

    fun compressImage(context: Context, uri: Uri): File? {
        return try {
            val inputStream = context.contentResolver.openInputStream(uri)
            val bitmap = BitmapFactory.decodeStream(inputStream)
            inputStream?.close()

            val tempFile = File.createTempFile("YASH_IMG_", ".jpg", context.cacheDir)
            val out = FileOutputStream(tempFile)
            bitmap?.compress(Bitmap.CompressFormat.JPEG, 90, out)
            out.flush()
            out.close()
            tempFile
        } catch (e: Exception) {
            null
        }
    }

    fun compressVideo(context: Context, uri: Uri): File? {
        return copyToCache(context, uri, "VID_")
    }

    fun copyToCache(context: Context, uri: Uri, prefix: String): File? {
        return try {
            val fileName = getFileName(context, uri) ?: "temp_file"
            val extension = fileName.substringAfterLast(".", "bin")
            val tempFile = File(context.cacheDir, "${prefix}${System.currentTimeMillis()}.$extension")
            
            context.contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { output -> input.copyTo(output) }
            }
            tempFile
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun getFileName(context: Context, uri: Uri): String? {
        var name: String? = null
        val cursor = context.contentResolver.query(uri, null, null, null, null)
        cursor?.use {
            if (it.moveToFirst()) {
                val nameIndex = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex != -1) {
                    name = it.getString(nameIndex)
                }
            }
        }
        return name
    }
}

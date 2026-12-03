package com.example.mycamera.presentation

import android.os.Bundle
import androidx.navigation.NavArgs
import java.io.Serializable

class PreviewFragmentArgs : NavArgs, Serializable {
    val photoUri: String

    constructor(photoUri: String) {
        this.photoUri = photoUri
    }

    constructor(bundle: Bundle) {
        photoUri = bundle.getString("photoUri", "")
    }

    fun toBundle(): Bundle {
        val result = Bundle()
        result.putString("photoUri", photoUri)
        return result
    }

    companion object {
        @JvmStatic
        fun fromBundle(bundle: Bundle): PreviewFragmentArgs {
            return PreviewFragmentArgs(bundle)
        }
    }
}

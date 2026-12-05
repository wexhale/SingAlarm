package com.singalarm.ui

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.singalarm.data.AlarmDao
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class RingtoneImportViewModel : ViewModel() {
    val instance = UUID.randomUUID().toString()
    var request by mutableStateOf<String?>(null)
        private set
    var result by mutableStateOf<ImportBatch?>(null)
        private set
    private var job: Job? = null

    fun begin(): String? {
        if (request != null) return null
        return UUID.randomUUID().toString().also { request = it }
    }

    fun receive(id: String?, context: Context, dao: AlarmDao, uris: List<Uri>) {
        if (id == null || request != id || job != null) return
        job = viewModelScope.launch {
            val batch = importDocuments(context, dao, uris)
            if (request == id) result = batch
        }
    }

    fun finish(id: String?) {
        if (id == null || request != id) return
        job?.cancel()
        job = null
        result = null
        request = null
    }
}

package com.music.spotui.ui.viewmodel

import com.music.spotui.di.Graph
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.music.spotui.data.api.CategoryBrowsePage
import com.music.spotui.data.api.Response
import com.music.spotui.ui.repository.AppRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class CategoryViewModel constructor(private val repository: AppRepository = Graph.repository) : ViewModel() {

    private val _browsePage: MutableStateFlow<Response<CategoryBrowsePage>> = MutableStateFlow(Response.Loading())
    val browsePage: StateFlow<Response<CategoryBrowsePage>> = _browsePage

    private var genreKey: String? = null

    fun load(genre: String) {
        if (genreKey == genre) return
        genreKey = genre
        viewModelScope.launch(Dispatchers.IO) {
            repository.provideCategoryBrowse(genre).collect { _browsePage.value = it }
        }
    }
}

package com.xyoye.storage_component.ui.weight

import android.view.Menu
import android.view.MenuItem
import android.view.inputmethod.EditorInfo
import androidx.appcompat.widget.SearchView
import androidx.appcompat.widget.SearchView.OnQueryTextListener
import androidx.appcompat.widget.SearchView.SearchAutoComplete
import com.xyoye.common_component.storage.StorageSortOption
import com.xyoye.data_component.enums.StorageSort
import com.xyoye.storage_component.R
import com.xyoye.storage_component.ui.activities.storage_file.StorageFileActivity

/**
 * Created by xyoye on 2023/3/31.
 */

class StorageFileMenus private constructor(
    private val activity: StorageFileActivity,
    menu: Menu
) {

    companion object {
        fun inflater(activity: StorageFileActivity, menu: Menu): StorageFileMenus {
            activity.menuInflater.inflate(R.menu.menu_storage_file, menu)
            return StorageFileMenus(activity, menu)
        }
    }

    private val searchItem = menu.findItem(R.id.item_search)
    private val sortNameItem = menu.findItem(R.id.action_sort_by_name)
    private val sortSizeItem = menu.findItem(R.id.action_sort_by_size)
    private val sortModifiedTimeItem = menu.findItem(R.id.action_sort_by_modified_time)
    private val sortOrderAsc = menu.findItem(R.id.action_sort_order_asc)
    private val sortDirectoryFirst = menu.findItem(R.id.action_sort_directory_first)

    private var mSearchView = searchItem.actionView as SearchView
    private var onTextChanged: ((String) -> Unit)? = null
    private var onSortChanged: (() -> Unit)? = null

    init {
        initSearchView()
        updateSortItem()
    }

    private fun initSearchView() {
        mSearchView.apply {
            isIconified = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            queryHint = getSearchHintText()
            findViewById<SearchAutoComplete>(R.id.search_src_text)?.textSize = 16f
        }

        mSearchView.setOnQueryTextListener(object : OnQueryTextListener {
            override fun onQueryTextSubmit(query: String): Boolean {
                mSearchView.clearFocus()
                return false
            }

            override fun onQueryTextChange(keyword: String): Boolean {
                onTextChanged?.invoke(keyword)
                return false
            }
        })
    }

    fun updateSortItem() {
        val pathKey = activity.currentSortPathKey()
        when (StorageSortOption.getSort(pathKey)) {
            StorageSort.NAME -> sortNameItem
            StorageSort.SIZE -> sortSizeItem
            StorageSort.MODIFIED_TIME -> sortModifiedTimeItem
        }.isChecked = true

        sortOrderAsc.isChecked = StorageSortOption.isAsc(pathKey)
        sortDirectoryFirst.isChecked = StorageSortOption.isDirectoryFirst(pathKey)
    }

    private fun getSearchHintText(): String {
        if (activity.storage.supportSearch()) {
            return "搜索当前媒体库"
        }
        return "搜索当前目录"
    }

    fun onOptionsItemSelected(item: MenuItem) {
        val pathKey = activity.currentSortPathKey()
        val changed = when (item.itemId) {
            R.id.action_sort_by_name -> StorageSortOption.setSort(StorageSort.NAME, pathKey)
            R.id.action_sort_by_size -> StorageSortOption.setSort(StorageSort.SIZE, pathKey)
            R.id.action_sort_by_modified_time -> StorageSortOption.setSort(StorageSort.MODIFIED_TIME, pathKey)
            R.id.action_sort_order_asc -> StorageSortOption.changeAsc(pathKey)
            R.id.action_sort_directory_first -> StorageSortOption.changeDirectoryFirst(pathKey)
            else -> false
        }
        if (changed) {
            updateSortItem()
            onSortChanged?.invoke()
        }
    }

    fun handleBackPressed(): Boolean {
        if (mSearchView.isIconified) {
            return false
        }
        mSearchView.onActionViewCollapsed()
        return true
    }

    fun onSearchTextChanged(block: (String) -> Unit) {
        onTextChanged = block
    }

    fun onSortTypeChanged(block: () -> Unit) {
        onSortChanged = block
    }
}
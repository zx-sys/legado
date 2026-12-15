package io.legado.app.ui.main.bookshelf

import android.widget.CheckBox
import android.widget.LinearLayout
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import io.legado.app.R
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.help.book.isLocal
import io.legado.app.help.config.LocalConfig
import io.legado.app.lib.dialogs.alert
import io.legado.app.model.SourceCallBack
import io.legado.app.model.localBook.LocalBook
import io.legado.app.utils.dpToPx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 书架长按菜单里的单书删除入口。 */
fun Fragment.confirmDeleteBook(book: Book) {
    val author = book.author.ifBlank { getString(R.string.read_record_no_author) }
    alert(titleResource = R.string.delete) {
        setMessage(getString(R.string.sure_del_any, "${book.name} · $author"))
        var deleteOriginalCheckBox: CheckBox? = null
        if (book.isLocal) {
            deleteOriginalCheckBox = CheckBox(requireContext()).apply {
                setText(R.string.delete_book_file)
                isChecked = LocalConfig.deleteBookOriginal
            }
            val view = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(16.dpToPx(), 0, 16.dpToPx(), 0)
                addView(deleteOriginalCheckBox)
            }
            customView { view }
        }
        yesButton {
            if (deleteOriginalCheckBox != null) {
                LocalConfig.deleteBookOriginal = deleteOriginalCheckBox.isChecked
            }
            deleteShelfBook(book, LocalConfig.deleteBookOriginal)
        }
        noButton()
    }
}

private fun Fragment.deleteShelfBook(book: Book, deleteOriginal: Boolean) {
    viewLifecycleOwner.lifecycleScope.launch {
        withContext(Dispatchers.IO) {
            if (!book.isLocal) {
                val source = appDb.bookSourceDao.getBookSource(book.origin)
                SourceCallBack.callBackBook(SourceCallBack.DEL_BOOK_SHELF, source, book)
            }
            book.delete()
            if (book.isLocal) {
                LocalBook.deleteBook(book, deleteOriginal)
            }
        }
    }
}

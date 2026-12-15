package io.legado.app.ui.main.bookshelf

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BookshelfDeleteEntryContractTest {

    @Test
    fun `long press menu exposes direct delete`() {
        assertTrue(
            read("res/menu/bookshelf_book_long_press.xml").contains("menu_delete_book")
        )
        assertTrue(read("res/values/strings.xml").contains("name=\"delete_book\""))
        assertTrue(read("res/values-zh/strings.xml").contains("name=\"delete_book\""))
    }

    @Test
    fun `both shelf styles route delete to shared action`() {
        assertTrue(
            read("java/io/legado/app/ui/main/bookshelf/style1/books/BooksFragment.kt")
                .contains("confirmDeleteBook(book)")
        )
        assertTrue(
            read("java/io/legado/app/ui/main/bookshelf/style2/BookshelfFragment2.kt")
                .contains("confirmDeleteBook(item)")
        )
    }

    @Test
    fun `delete action uses canonical book deletion and local file choice`() {
        val action = read("java/io/legado/app/ui/main/bookshelf/BookDeleteAction.kt")
        assertTrue(action.contains("book.delete()"))
        assertTrue(action.contains("SourceCallBack.DEL_BOOK_SHELF"))
        assertTrue(action.contains("LocalBook.deleteBook(book, deleteOriginal)"))
        assertTrue(action.contains("LocalConfig.deleteBookOriginal"))
    }

    private fun read(path: String): String {
        val candidates = listOf(
            File("src/main/$path"),
            File("app/src/main/$path"),
        )
        return candidates.firstOrNull { it.isFile }?.readText()
            ?: error("Missing project file: $path")
    }
}

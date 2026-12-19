package com.edde746.plezy.books

import kotlinx.io.files.Path

internal actual fun temporaryBook(): Path = Path(java.io.File.createTempFile("plezy-", ".book").toString())

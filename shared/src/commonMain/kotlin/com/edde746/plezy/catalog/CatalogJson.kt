package com.edde746.plezy.catalog

import kotlin.time.Instant

/** A catalog enum whose [id] is its name in stored settings or a provider's answers. */
interface CatalogWireEnum {
    val id: String
}

/** The entry of [E] whose [CatalogWireEnum.id] is exactly [id]; null for anything else. */
inline fun <reified E> catalogEnumOf(id: String?): E? where E : Enum<E>, E : CatalogWireEnum =
    if (id == null) null else enumValues<E>().firstOrNull { it.id == id }

/**
 * An ISO-8601 instant; a value without an offset reads as UTC and a bare `YYYY-MM-DD` as UTC midnight. Null when
 * missing, blank or unparseable.
 */
fun parseCatalogInstant(raw: String?): Instant? {
    val value = raw?.trim()
    if (value.isNullOrEmpty()) return null
    return Instant.parseOrNull(value) ?: Instant.parseOrNull(value + "Z") ?: Instant.parseOrNull(value + "T00:00:00Z")
}

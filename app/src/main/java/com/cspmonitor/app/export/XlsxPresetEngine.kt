package com.cspmonitor.app.export

import com.cspmonitor.app.data.db.ReportParameterEntity
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

enum class UnmatchedCspPolicy(val label: String, val description: String) {
    KEEP_EXISTING("Keep existing", "Leave other/unmatched CSP rows untouched"),
    WRITE_ZERO("Fill 0", "Write 0 for unmatched or unreported CSPs"),
    CLEAR_CELL("Clear cell", "Clear mapped parameter cells for unmatched CSPs");

    companion object {
        fun fromName(raw: String?): UnmatchedCspPolicy =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: KEEP_EXISTING
    }
}

data class XlsxSheetInfo(
    val name: String,
    val path: String
)

data class XlsxColumnInfo(
    val colLetter: String,
    val headerText: String,
    val sampleValue: String
)

data class XlsxSheetPreview(
    val sheet: XlsxSheetInfo,
    val headerRowNumber: Int,
    val columns: List<XlsxColumnInfo>,
    val rowValuesByRowNumber: Map<Int, Map<String, String>>,
    val suggestedCspIdCol: String,
    val suggestedParamMap: Map<String, String>
)

data class XlsxTemplateInspection(
    val sheets: List<XlsxSheetInfo>,
    val selectedSheetPreview: XlsxSheetPreview
)

data class XlsxFillResult(
    val totalCspRowsInSheet: Int,
    val matchedAppCsps: Int,
    val otherCspRowsInSheet: Int,
    val updatedCells: Int
)

/**
 * Pure ZIP + OOXML DOM engine for inspecting uploaded `.xlsx` workbooks and
 * populating them in-place while preserving sheets, styles, borders, column
 * widths, merged cells, formulas, and unrelated columns/rows.
 */
object XlsxPresetEngine {

    private const val SPREADSHEET_NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private const val REL_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    fun inspectWorkbook(
        xlsxBytes: ByteArray,
        parameters: List<ReportParameterEntity>,
        preferredSheetPath: String? = null,
        preferredHeaderRow: Int? = null
    ): Result<XlsxTemplateInspection> = runCatching {
        val entries = readZipEntries(ByteArrayInputStream(xlsxBytes))
        val sheets = parseWorkbookSheets(entries)
        require(sheets.isNotEmpty()) { "No worksheets found in this Excel (.xlsx) file" }
        val sharedStrings = parseSharedStrings(entries["xl/sharedStrings.xml"])
        val targetSheet = sheets.firstOrNull { it.path == preferredSheetPath } ?: sheets.first()
        val sheetBytes = entries[targetSheet.path]
            ?: error("Worksheet XML missing: ${targetSheet.path}")
        val preview = inspectSheet(
            sheet = targetSheet,
            sheetXmlBytes = sheetBytes,
            sharedStrings = sharedStrings,
            parameters = parameters,
            preferredHeaderRow = preferredHeaderRow
        )
        XlsxTemplateInspection(
            sheets = sheets,
            selectedSheetPreview = preview
        )
    }

    fun inspectSheet(
        sheet: XlsxSheetInfo,
        sheetXmlBytes: ByteArray,
        sharedStrings: List<String>,
        parameters: List<ReportParameterEntity>,
        preferredHeaderRow: Int? = null
    ): XlsxSheetPreview {
        val doc = parseXml(sheetXmlBytes)
        val rowMap = extractSheetRows(doc, sharedStrings)
        val headerRow = preferredHeaderRow?.takeIf { it >= 1 } ?: detectHeaderRow(rowMap, parameters)
        val headerCells = rowMap[headerRow].orEmpty()

        val allCols = linkedSetOf<String>()
        allCols.addAll(headerCells.keys)
        rowMap.entries.asSequence()
            .filter { it.key > headerRow }
            .take(40)
            .forEach { allCols.addAll(it.value.keys) }

        val sortedCols = allCols.sortedWith(compareBy({ colIndex(it) }, { it }))
        val columns = sortedCols.map { col ->
            val header = headerCells[col].orEmpty().trim()
            val sample = rowMap.entries
                .firstOrNull { it.key > headerRow && !it.value[col].isNullOrBlank() }
                ?.value?.get(col)
                .orEmpty()
                .trim()
            XlsxColumnInfo(
                colLetter = col,
                headerText = header.ifBlank { "Column $col" },
                sampleValue = sample
            )
        }

        val suggestedCspCol = detectCspIdColumn(columns)
        val suggestedParams = detectParameterColumns(columns, suggestedCspCol, parameters)

        return XlsxSheetPreview(
            sheet = sheet,
            headerRowNumber = headerRow,
            columns = columns,
            rowValuesByRowNumber = rowMap,
            suggestedCspIdCol = suggestedCspCol,
            suggestedParamMap = suggestedParams
        )
    }

    fun countCspMatches(
        inspection: XlsxSheetPreview,
        cspIdColumn: String,
        knownAppCspIds: Set<String>
    ): Pair<Int, Int> {
        if (cspIdColumn.isBlank()) return 0 to 0
        val normalizedKnown = knownAppCspIds.map { normalizeId(it) }.toSet()
        var matched = 0
        var other = 0
        inspection.rowValuesByRowNumber.forEach { (rowNum, cols) ->
            if (rowNum <= inspection.headerRowNumber) return@forEach
            val rawId = cols[cspIdColumn]?.trim().orEmpty()
            if (rawId.isBlank() || isSummaryLabel(rawId)) return@forEach
            if (normalizeId(rawId) in normalizedKnown) matched++ else other++
        }
        return matched to other
    }

    fun matchedCspIdsInSheetOrder(
        inspection: XlsxSheetPreview,
        cspIdColumn: String,
        knownAppCspIds: Set<String>
    ): List<String> {
        if (cspIdColumn.isBlank()) return emptyList()
        val canonicalToAppId = knownAppCspIds.associateBy { normalizeId(it) }
        val ordered = mutableListOf<String>()
        inspection.rowValuesByRowNumber.forEach { (rowNum, cols) ->
            if (rowNum <= inspection.headerRowNumber) return@forEach
            val rawId = cols[cspIdColumn]?.trim().orEmpty()
            if (rawId.isBlank() || isSummaryLabel(rawId)) return@forEach
            canonicalToAppId[normalizeId(rawId)]?.let { ordered += it }
        }
        return ordered
    }

    fun fillWorkbookFromTemplate(
        templateBytes: ByteArray,
        sheetPath: String,
        headerRowNumber: Int,
        cspIdColumn: String,
        paramColumnMap: Map<String, String>,
        dateCellRef: String,
        dateDisplay: String,
        achievementsByCspId: Map<String, Map<String, Int>>,
        unmatchedPolicy: UnmatchedCspPolicy,
        out: OutputStream
    ): Result<XlsxFillResult> = runCatching {
        val entries = readZipEntries(ByteArrayInputStream(templateBytes))
        val targetBytes = entries[sheetPath]
            ?: error("Target sheet '$sheetPath' not found in preset workbook")
        val sharedStrings = parseSharedStrings(entries["xl/sharedStrings.xml"])

        val doc = parseXml(targetBytes)
        val normalizedAch = achievementsByCspId.entries.associate { (id, map) ->
            normalizeId(id) to map
        }

        // Update optional date cell if configured
        val cleanDateRef = dateCellRef.trim().uppercase(Locale.US)
        if (cleanDateRef.isNotEmpty() && parseCellRef(cleanDateRef) != null && dateDisplay.isNotBlank()) {
            val (dCol, dRow) = parseCellRef(cleanDateRef)!!
            val rowEl = findOrCreateRow(doc, dRow)
            val cellEl = findOrCreateCell(doc, rowEl, cleanDateRef, dCol)
            if (!hasFormula(cellEl)) {
                setStringCell(doc, cellEl, dateDisplay)
            }
        }

        var totalCspRows = 0
        var matchedRows = 0
        var otherRows = 0
        var updatedCells = 0

        val rowElements = doc.getElementsByTagNameNS("*", "row")
        // Capture the first style attribute seen per mapped column below headerRow so newly created cells match formatting
        val columnDefaultStyles = mutableMapOf<String, String>()
        for (i in 0 until rowElements.length) {
            val rowEl = rowElements.item(i) as? Element ?: continue
            val rowNum = rowEl.getAttribute("r").toIntOrNull() ?: continue
            if (rowNum <= headerRowNumber) continue
            val children = rowEl.childNodes
            for (j in 0 until children.length) {
                val c = children.item(j) as? Element ?: continue
                if (c.localName != "c") continue
                val col = parseCellRef(c.getAttribute("r"))?.first ?: continue
                val s = c.getAttribute("s")
                if (col in paramColumnMap && s.isNotBlank() && !columnDefaultStyles.containsKey(col)) {
                    columnDefaultStyles[col] = s
                }
            }
        }

        for (i in 0 until rowElements.length) {
            val rowEl = rowElements.item(i) as? Element ?: continue
            val rowNum = rowEl.getAttribute("r").toIntOrNull() ?: continue
            if (rowNum <= headerRowNumber) continue

            val rowCellsByCol = linkedMapOf<String, Element>()
            val children = rowEl.childNodes
            for (j in 0 until children.length) {
                val c = children.item(j) as? Element ?: continue
                if (c.localName != "c") continue
                val ref = c.getAttribute("r")
                val parsed = parseCellRef(ref) ?: continue
                rowCellsByCol[parsed.first] = c
            }

            // Clear stale cached values on formula cells so Excel recalculates totals
            rowCellsByCol.values.forEach { cell ->
                if (hasFormula(cell)) {
                    removeChildByName(cell, "v")
                }
            }

            val cspCell = rowCellsByCol[cspIdColumn]
            val rawCspId = cspCell?.let { readCellText(it, sharedStrings) }?.trim().orEmpty()
            if (rawCspId.isBlank() || isSummaryLabel(rawCspId)) continue

            totalCspRows++
            val cspAch = normalizedAch[normalizeId(rawCspId)]
            if (cspAch != null) {
                matchedRows++
                paramColumnMap.forEach { (colLetter, paramCode) ->
                    val ref = "$colLetter$rowNum"
                    val cellEl = rowCellsByCol[colLetter] ?: findOrCreateCell(
                        doc, rowEl, ref, colLetter, columnDefaultStyles[colLetter]
                    )
                    if (!hasFormula(cellEl)) {
                        val value = cspAch[paramCode] ?: 0
                        setNumericCell(doc, cellEl, value)
                        updatedCells++
                    }
                }
            } else {
                otherRows++
                when (unmatchedPolicy) {
                    UnmatchedCspPolicy.KEEP_EXISTING -> Unit
                    UnmatchedCspPolicy.WRITE_ZERO -> {
                        paramColumnMap.keys.forEach { colLetter ->
                            val ref = "$colLetter$rowNum"
                            val cellEl = rowCellsByCol[colLetter] ?: findOrCreateCell(
                                doc, rowEl, ref, colLetter, columnDefaultStyles[colLetter]
                            )
                            if (!hasFormula(cellEl)) {
                                setNumericCell(doc, cellEl, 0)
                                updatedCells++
                            }
                        }
                    }
                    UnmatchedCspPolicy.CLEAR_CELL -> {
                        paramColumnMap.keys.forEach { colLetter ->
                            val cellEl = rowCellsByCol[colLetter] ?: return@forEach
                            if (!hasFormula(cellEl)) {
                                clearCell(cellEl)
                                updatedCells++
                            }
                        }
                    }
                }
            }
        }

        val updatedSheetBytes = serializeXml(doc)
        val updatedWorkbookBytes = entries["xl/workbook.xml"]?.let { ensureFullCalcOnLoad(it) }

        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, rawBytes) ->
                val payload = when (name) {
                    sheetPath -> updatedSheetBytes
                    "xl/workbook.xml" -> updatedWorkbookBytes ?: rawBytes
                    else -> rawBytes
                }
                zip.putNextEntry(ZipEntry(name))
                zip.write(payload)
                zip.closeEntry()
            }
        }

        XlsxFillResult(
            totalCspRowsInSheet = totalCspRows,
            matchedAppCsps = matchedRows,
            otherCspRowsInSheet = otherRows,
            updatedCells = updatedCells
        )
    }

    private fun readZipEntries(input: InputStream): LinkedHashMap<String, ByteArray> {
        val map = linkedMapOf<String, ByteArray>()
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    map[entry.name] = zip.readBytes()
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return map
    }

    private fun parseWorkbookSheets(entries: Map<String, ByteArray>): List<XlsxSheetInfo> {
        val workbookBytes = entries["xl/workbook.xml"] ?: return emptyList()
        val relsBytes = entries["xl/_rels/workbook.xml.rels"]

        val relTargets = mutableMapOf<String, String>()
        if (relsBytes != null) {
            val relDoc = parseXml(relsBytes)
            val rels = relDoc.getElementsByTagNameNS("*", "Relationship")
            for (i in 0 until rels.length) {
                val el = rels.item(i) as? Element ?: continue
                val id = el.getAttribute("Id")
                val target = el.getAttribute("Target")
                if (id.isNotBlank() && target.isNotBlank()) {
                    val normalized = target.trimStart('/')
                    relTargets[id] = if (normalized.startsWith("xl/")) normalized else "xl/$normalized"
                }
            }
        }

        val wbDoc = parseXml(workbookBytes)
        val sheetNodes = wbDoc.getElementsByTagNameNS("*", "sheet")
        val sheets = mutableListOf<XlsxSheetInfo>()
        for (i in 0 until sheetNodes.length) {
            val el = sheetNodes.item(i) as? Element ?: continue
            val name = el.getAttribute("name").ifBlank { "Sheet${i + 1}" }
            val rId = el.getAttributeNS(REL_NS, "id").ifBlank { el.getAttribute("r:id") }
            val path = relTargets[rId] ?: "xl/worksheets/sheet${i + 1}.xml"
            if (entries.containsKey(path)) {
                sheets += XlsxSheetInfo(name = name, path = path)
            }
        }
        return sheets
    }

    private fun parseSharedStrings(bytes: ByteArray?): List<String> {
        if (bytes == null) return emptyList()
        val doc = parseXml(bytes)
        val siNodes = doc.getElementsByTagNameNS("*", "si")
        val result = ArrayList<String>(siNodes.length)
        for (i in 0 until siNodes.length) {
            val si = siNodes.item(i) as? Element ?: continue
            val tNodes = si.getElementsByTagNameNS("*", "t")
            val sb = StringBuilder()
            for (j in 0 until tNodes.length) {
                sb.append(tNodes.item(j).textContent.orEmpty())
            }
            result += sb.toString()
        }
        return result
    }

    private fun extractSheetRows(doc: Document, sharedStrings: List<String>): Map<Int, Map<String, String>> {
        val rows = linkedMapOf<Int, Map<String, String>>()
        val rowNodes = doc.getElementsByTagNameNS("*", "row")
        for (i in 0 until rowNodes.length) {
            val rowEl = rowNodes.item(i) as? Element ?: continue
            val rowNum = rowEl.getAttribute("r").toIntOrNull() ?: continue
            val cols = linkedMapOf<String, String>()
            val children = rowEl.childNodes
            for (j in 0 until children.length) {
                val c = children.item(j) as? Element ?: continue
                if (c.localName != "c") continue
                val parsed = parseCellRef(c.getAttribute("r")) ?: continue
                val text = readCellText(c, sharedStrings).trim()
                if (text.isNotEmpty()) {
                    cols[parsed.first] = text
                }
            }
            if (cols.isNotEmpty()) {
                rows[rowNum] = cols
            }
        }
        return rows
    }

    private fun readCellText(cell: Element, sharedStrings: List<String>): String {
        val type = cell.getAttribute("t")
        if (type == "inlineStr") {
            val isNode = findFirstChild(cell, "is")
            if (isNode != null) {
                val tNodes = isNode.getElementsByTagNameNS("*", "t")
                val sb = StringBuilder()
                for (i in 0 until tNodes.length) {
                    sb.append(tNodes.item(i).textContent.orEmpty())
                }
                return sb.toString()
            }
        }
        val vNode = findFirstChild(cell, "v") ?: return ""
        val raw = vNode.textContent.orEmpty()
        return if (type == "s") {
            val idx = raw.trim().toIntOrNull()
            if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else raw
        } else {
            raw
        }
    }

    private fun detectHeaderRow(
        rowMap: Map<Int, Map<String, String>>,
        parameters: List<ReportParameterEntity>
    ): Int {
        val paramTokens = parameters.flatMap { listOf(it.code, it.shortName, it.displayName) }
            .map { normalizeHeader(it) }
            .filter { it.isNotBlank() }
            .toSet()

        var bestRow = rowMap.keys.minOrNull() ?: 1
        var bestScore = Int.MIN_VALUE

        rowMap.entries.asSequence().take(15).forEach { (rowNum, cols) ->
            var score = cols.size
            cols.values.forEach { text ->
                val norm = normalizeHeader(text)
                if (norm.contains("cspid") || norm.contains("cspcode") || norm.contains("koid")) {
                    score += 30
                }
                if (norm in paramTokens) {
                    score += 12
                }
            }
            if (score > bestScore) {
                bestScore = score
                bestRow = rowNum
            }
        }
        return bestRow
    }

    private fun detectCspIdColumn(columns: List<XlsxColumnInfo>): String {
        val exact = columns.firstOrNull {
            val n = normalizeHeader(it.headerText)
            n == "cspid" || n == "cspcode" || n == "koid"
        }
        if (exact != null) return exact.colLetter
        val partial = columns.firstOrNull {
            val n = normalizeHeader(it.headerText)
            (n.contains("csp") && (n.contains("id") || n.contains("code"))) || n == "id"
        }
        return partial?.colLetter ?: columns.firstOrNull()?.colLetter.orEmpty()
    }

    private fun detectParameterColumns(
        columns: List<XlsxColumnInfo>,
        cspIdColumn: String,
        parameters: List<ReportParameterEntity>
    ): Map<String, String> {
        val aliasToCode = mutableMapOf<String, String>()
        parameters.forEach { p ->
            aliasToCode[normalizeHeader(p.code)] = p.code
            aliasToCode[normalizeHeader(p.shortName)] = p.code
            aliasToCode[normalizeHeader(p.displayName)] = p.code
        }
        // Helpful common banking shorthand aliases
        val commonAliases = mapOf(
            "pmjdy" to "JDY",
            "jdy" to "JDY",
            "pmjjby" to "PMJJBY",
            "pmsby" to "PMSBY",
            "apy" to "APY",
            "rekyc" to "INOP_REKYC",
            "inoprekyc" to "INOP_REKYC",
            "inoperativerekyc" to "INOP_REKYC",
            "qrrekyc" to "QR_REKYC",
            "qrcoderekyc" to "QR_REKYC",
            "inopbr" to "INOP_REKYC_BR_SUBMIT",
            "inoprekycbrsubmit" to "INOP_REKYC_BR_SUBMIT",
            "wabnk" to "WHATSAPP_BANKING",
            "whatsappbanking" to "WHATSAPP_BANKING"
        )
        val validCodes = parameters.map { it.code }.toSet()
        commonAliases.forEach { (alias, code) ->
            if (code in validCodes && !aliasToCode.containsKey(alias)) {
                aliasToCode[alias] = code
            }
        }

        val mapped = linkedMapOf<String, String>()
        val usedCodes = mutableSetOf<String>()
        columns.forEach { col ->
            if (col.colLetter == cspIdColumn) return@forEach
            val norm = normalizeHeader(col.headerText)
            val match = aliasToCode[norm]
            if (match != null && match !in usedCodes) {
                mapped[col.colLetter] = match
                usedCodes += match
            }
        }
        return mapped
    }

    private fun findOrCreateRow(doc: Document, rowNum: Int): Element {
        val sheetData = doc.getElementsByTagNameNS("*", "sheetData").item(0) as? Element
            ?: error("Worksheet has no sheetData element")
        val existingRows = sheetData.childNodes
        var insertBefore: Node? = null
        for (i in 0 until existingRows.length) {
            val el = existingRows.item(i) as? Element ?: continue
            if (el.localName != "row") continue
            val r = el.getAttribute("r").toIntOrNull() ?: continue
            if (r == rowNum) return el
            if (r > rowNum && insertBefore == null) {
                insertBefore = el
            }
        }
        val rowEl = doc.createElementNS(SPREADSHEET_NS, "row")
        rowEl.setAttribute("r", rowNum.toString())
        if (insertBefore != null) sheetData.insertBefore(rowEl, insertBefore)
        else sheetData.appendChild(rowEl)
        return rowEl
    }

    private fun findOrCreateCell(
        doc: Document,
        rowEl: Element,
        cellRef: String,
        colLetter: String,
        defaultStyle: String? = null
    ): Element {
        val targetIdx = colIndex(colLetter)
        val children = rowEl.childNodes
        var insertBefore: Node? = null
        for (i in 0 until children.length) {
            val el = children.item(i) as? Element ?: continue
            if (el.localName != "c") continue
            val parsed = parseCellRef(el.getAttribute("r")) ?: continue
            val idx = colIndex(parsed.first)
            if (idx == targetIdx) return el
            if (idx > targetIdx && insertBefore == null) {
                insertBefore = el
            }
        }
        val cellEl = doc.createElementNS(SPREADSHEET_NS, "c")
        cellEl.setAttribute("r", cellRef)
        if (!defaultStyle.isNullOrBlank()) {
            cellEl.setAttribute("s", defaultStyle)
        }
        if (insertBefore != null) rowEl.insertBefore(cellEl, insertBefore)
        else rowEl.appendChild(cellEl)
        return cellEl
    }

    private fun hasFormula(cell: Element): Boolean = findFirstChild(cell, "f") != null

    private fun setNumericCell(doc: Document, cell: Element, value: Int) {
        cell.removeAttribute("t")
        removeChildByName(cell, "is")
        val vEl = findFirstChild(cell, "v") ?: doc.createElementNS(SPREADSHEET_NS, "v").also { cell.appendChild(it) }
        vEl.textContent = value.toString()
    }

    private fun setStringCell(doc: Document, cell: Element, text: String) {
        cell.setAttribute("t", "inlineStr")
        removeChildByName(cell, "v")
        removeChildByName(cell, "is")
        val isEl = doc.createElementNS(SPREADSHEET_NS, "is")
        val tEl = doc.createElementNS(SPREADSHEET_NS, "t")
        tEl.setAttribute("xml:space", "preserve")
        tEl.textContent = text
        isEl.appendChild(tEl)
        cell.appendChild(isEl)
    }

    private fun clearCell(cell: Element) {
        cell.removeAttribute("t")
        removeChildByName(cell, "v")
        removeChildByName(cell, "is")
    }

    private fun ensureFullCalcOnLoad(workbookBytes: ByteArray): ByteArray? = runCatching {
        val doc = parseXml(workbookBytes)
        val calcPr = doc.getElementsByTagNameNS("*", "calcPr").item(0) as? Element
        if (calcPr != null) {
            calcPr.setAttribute("fullCalcOnLoad", "1")
        }
        serializeXml(doc)
    }.getOrNull()

    private fun findFirstChild(parent: Element, localName: String): Element? {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val el = children.item(i) as? Element ?: continue
            if (el.localName == localName) return el
        }
        return null
    }

    private fun removeChildByName(parent: Element, localName: String) {
        val toRemove = mutableListOf<Node>()
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val el = children.item(i) as? Element ?: continue
            if (el.localName == localName) toRemove += el
        }
        toRemove.forEach { parent.removeChild(it) }
    }

    private fun parseXml(bytes: ByteArray): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
    }

    private fun serializeXml(doc: Document): ByteArray {
        val out = ByteArrayOutputStream()
        val transformer = TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
            setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no")
        }
        transformer.transform(DOMSource(doc), StreamResult(out))
        return out.toByteArray()
    }

    fun parseCellRef(ref: String): Pair<String, Int>? {
        val clean = ref.trim().uppercase(Locale.US)
        if (clean.isEmpty()) return null
        val split = clean.indexOfFirst { it.isDigit() }
        if (split <= 0) return null
        val col = clean.substring(0, split)
        val row = clean.substring(split).toIntOrNull() ?: return null
        if (!col.all { it in 'A'..'Z' } || row <= 0) return null
        return col to row
    }

    fun colIndex(colLetter: String): Int {
        var result = 0
        for (ch in colLetter.uppercase(Locale.US)) {
            if (ch in 'A'..'Z') {
                result = result * 26 + (ch - 'A' + 1)
            }
        }
        return result
    }

    private fun normalizeHeader(raw: String): String =
        raw.lowercase(Locale.US).filter { it.isLetterOrDigit() }

    private fun normalizeId(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        // Handle Excel numeric representations like "32250071.0" or "3.2250071E7"
        val bd = trimmed.toBigDecimalOrNull()
        if (bd != null) {
            val stripped = bd.stripTrailingZeros()
            if (stripped.scale() <= 0) {
                return runCatching { stripped.toBigIntegerExact().toString() }
                    .getOrElse { trimmed.uppercase(Locale.US) }
            }
        }
        return trimmed.uppercase(Locale.US)
    }

    private fun isSummaryLabel(raw: String): Boolean {
        val norm = raw.trim().uppercase(Locale.US)
        return norm == "TOTAL" || norm == "GRAND TOTAL" || norm == "SUBTOTAL"
    }
}

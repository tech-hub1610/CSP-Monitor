package com.cspmonitor.app.data.repository

data class ParsedImportSubKo(
    val name: String,
    val contact: String
)

data class ParsedImportCspRow(
    val rowNumber: Int,
    val cspId: String,
    val cspName: String,
    val mainKoContact: String,
    val branchName: String,
    val branchCode: String,
    val subKos: List<ParsedImportSubKo>,
    val remarks: String = ""
)

data class InvalidImportRow(
    val rowNumber: Int,
    val rawLine: String,
    val reason: String
)

data class ImportPreviewResult(
    val validRows: List<ParsedImportCspRow>,
    val invalidRows: List<InvalidImportRow>,
    val warnings: List<String>
)

object CspImportParser {

    fun parseCsv(
        csvContent: String,
        existingCspIds: Set<String>
    ): ImportPreviewResult {
        val lines = csvContent.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }

        if (lines.isEmpty()) {
            return ImportPreviewResult(emptyList(), emptyList(), listOf("CSV file is empty."))
        }

        val firstCells = parseCsvLine(lines.first()).map { it.lowercase().trim() }
        val hasHeader = firstCells.any {
            it.contains("csp") || it.contains("branch") || it.contains("name") || it.contains("contact")
        }

        val dataStart = if (hasHeader) 1 else 0
        val valid = mutableListOf<ParsedImportCspRow>()
        val invalid = mutableListOf<InvalidImportRow>()
        val warnings = mutableListOf<String>()
        val seenIdsInFile = mutableSetOf<String>()

        for (idx in dataStart until lines.size) {
            val rowNum = idx + 1
            val raw = lines[idx]
            val cells = parseCsvLine(raw)

            if (cells.size < 5) {
                invalid.add(
                    InvalidImportRow(
                        rowNum,
                        raw,
                        "Expected at least 5 columns (CSP ID, CSP Name, Main KO Contact, Branch, Branch Code)."
                    )
                )
                continue
            }

            val cspId = cells[0].trim().uppercase()
            val cspName = cells[1].trim()
            val mainContact = normalizePhone(cells[2])
            val branchName = cells[3].trim()
            val branchCode = cells[4].trim().uppercase()

            if (cspId.isBlank()) {
                invalid.add(InvalidImportRow(rowNum, raw, "Missing CSP ID."))
                continue
            }
            if (cspId in existingCspIds) {
                invalid.add(InvalidImportRow(rowNum, raw, "Duplicate CSP ID '$cspId' already exists in database."))
                continue
            }
            if (!seenIdsInFile.add(cspId)) {
                invalid.add(InvalidImportRow(rowNum, raw, "Duplicate CSP ID '$cspId' inside import file."))
                continue
            }
            if (cspName.isBlank()) {
                invalid.add(InvalidImportRow(rowNum, raw, "Missing CSP Name (Main KO)."))
                continue
            }
            if (!isValidPhone(mainContact)) {
                invalid.add(InvalidImportRow(rowNum, raw, "Invalid Main KO phone number '${cells[2]}'."))
                continue
            }
            if (branchName.isBlank() || branchCode.isBlank()) {
                invalid.add(InvalidImportRow(rowNum, raw, "Missing Branch Name or Branch Code."))
                continue
            }

            // Parse Sub KOs (columns 5..14 in pairs: Name, Contact) up to 5 Sub KOs
            val subKos = mutableListOf<ParsedImportSubKo>()
            var subKoError: String? = null
            var col = 5
            var subIndex = 1
            while (col < cells.size && subIndex <= 5) {
                val sName = cells.getOrNull(col)?.trim().orEmpty()
                val sPhoneRaw = cells.getOrNull(col + 1)?.trim().orEmpty()
                if (sName.isNotBlank() || sPhoneRaw.isNotBlank()) {
                    val sPhone = normalizePhone(sPhoneRaw)
                    if (sName.isBlank()) {
                        subKoError = "Sub KO $subIndex name is missing."
                        break
                    }
                    if (!isValidPhone(sPhone)) {
                        subKoError = "Invalid Sub KO $subIndex phone '$sPhoneRaw'."
                        break
                    }
                    subKos.add(ParsedImportSubKo(sName, sPhone))
                }
                col += 2
                subIndex++
            }

            if (subKoError != null) {
                invalid.add(InvalidImportRow(rowNum, raw, subKoError))
                continue
            }

            if (cells.size > 15 && cells[15].isNotBlank()) {
                warnings.add("Row $rowNum ($cspId): Extra columns beyond 5 Sub KOs were ignored (maximum 5 Sub KOs allowed).")
            }

            valid.add(
                ParsedImportCspRow(
                    rowNumber = rowNum,
                    cspId = cspId,
                    cspName = cspName,
                    mainKoContact = mainContact,
                    branchName = branchName,
                    branchCode = branchCode,
                    subKos = subKos
                )
            )
        }

        return ImportPreviewResult(valid, invalid, warnings)
    }

    fun normalizePhone(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return if (digits.length == 12 && digits.startsWith("91")) {
            digits.substring(2)
        } else if (digits.length == 11 && digits.startsWith("0")) {
            digits.substring(1)
        } else {
            digits
        }
    }

    fun isValidPhone(normalized: String): Boolean {
        return normalized.length in 10..13 && normalized.all { it.isDigit() }
    }

    fun parseCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                c == ',' && !inQuotes -> {
                    result.add(sb.toString())
                    sb.clear()
                }
                else -> sb.append(c)
            }
            i++
        }
        result.add(sb.toString())
        return result
    }
}

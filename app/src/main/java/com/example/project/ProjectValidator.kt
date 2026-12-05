package com.example.project

import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

object ProjectValidator {

    val SUPPORTED_BUILTIN_MODULES = setOf(
        "http", "node:http",
        "ws",
        "express",
        "fs", "node:fs",
        "path", "node:path",
        "url", "node:url",
        "events", "node:events",
        "querystring", "node:querystring",
        "buffer", "node:buffer",
        "util", "node:util",
        "crypto", "node:crypto"
    )

    private val REQUIRE_REGEX = Regex("""require\s*\(\s*['"]([^'"]+)['"]\s*\)""")
    private val IMPORT_FROM_REGEX = Regex("""import\s+[\s\S]*?\s+from\s+['"]([^'"]+)['"]""")
    private val ASSET_REF_REGEX = Regex("""(?:src|href)\s*=\s*['"]([^'"]+)['"]""", RegexOption.IGNORE_CASE)
    private val HTML_TAG_REGEX = Regex("""<\s*(?:!doctype\s+html|html|head|body|canvas|script|div)\b""", RegexOption.IGNORE_CASE)

    fun validateProjectDirectory(
        projectDir: File,
        entryHtml: String = "index.html",
        serverJs: String = "server.js"
    ): ProjectValidationResult {
        val issues = mutableListOf<ValidationIssue>()
        val detectedModules = linkedSetOf<String>()
        val unsupportedModules = linkedSetOf<String>()
        val missingAssets = mutableListOf<String>()
        val syntaxWarnings = mutableListOf<String>()

        if (!projectDir.exists() || !projectDir.isDirectory) {
            issues += ValidationIssue(
                ValidationSeverity.ERROR,
                "Project directory missing",
                "Expected project folder at ${projectDir.name} does not exist."
            )
            return ProjectValidationResult(
                isCompatible = false,
                hasHtmlEntry = false,
                hasServerJs = false,
                detectedModules = emptyList(),
                unsupportedModules = emptyList(),
                missingAssets = emptyList(),
                syntaxWarnings = emptyList(),
                issues = issues
            )
        }

        val htmlFile = resolveSafeChild(projectDir, entryHtml)
        val hasHtml = htmlFile != null && htmlFile.exists() && htmlFile.isFile
        if (!hasHtml) {
            issues += ValidationIssue(
                ValidationSeverity.ERROR,
                "Missing HTML entry point",
                "Could not find '$entryHtml'. Import an HTML game file or ZIP containing $entryHtml."
            )
        } else {
            val htmlText = htmlFile.readText(Charsets.UTF_8)
            if (htmlText.isBlank()) {
                issues += ValidationIssue(
                    ValidationSeverity.ERROR,
                    "Empty HTML file",
                    "'$entryHtml' is empty and cannot render a game."
                )
            } else if (!HTML_TAG_REGEX.containsMatchIn(htmlText)) {
                issues += ValidationIssue(
                    ValidationSeverity.WARNING,
                    "Unusual HTML structure",
                    "'$entryHtml' does not contain standard HTML tags (<html>, <body>, <canvas>, <script>)."
                )
            }

            // Inspect local asset references in HTML
            ASSET_REF_REGEX.findAll(htmlText).forEach { match ->
                val rawRef = match.groupValues[1].trim()
                if (isLocalAssetRef(rawRef)) {
                    val cleanRef = rawRef.substringBefore('?').substringBefore('#')
                    val assetFile = resolveSafeChild(projectDir, cleanRef)
                    if (assetFile == null || !assetFile.exists()) {
                        missingAssets += cleanRef
                    }
                }
            }
            if (missingAssets.isNotEmpty()) {
                issues += ValidationIssue(
                    ValidationSeverity.WARNING,
                    "Missing local assets (${missingAssets.size})",
                    "Referenced in $entryHtml but not found: ${missingAssets.take(4).joinToString(", ")}"
                )
            }
        }

        val serverFile = resolveSafeChild(projectDir, serverJs)
        val hasServer = serverFile != null && serverFile.exists() && serverFile.isFile
        if (!hasServer) {
            issues += ValidationIssue(
                ValidationSeverity.ERROR,
                "Missing multiplayer server ($serverJs)",
                "No '$serverJs' file was found. Associate a server.js file before hosting multiplayer."
            )
        } else {
            val serverCode = serverFile.readText(Charsets.UTF_8)
            if (serverCode.isBlank()) {
                issues += ValidationIssue(
                    ValidationSeverity.ERROR,
                    "Empty $serverJs",
                    "'$serverJs' has no executable JavaScript code."
                )
            } else {
                // Check JS delimiter balance / obvious syntax errors
                checkBasicJsSyntax(serverCode)?.let { syntaxErr ->
                    syntaxWarnings += syntaxErr
                    issues += ValidationIssue(
                        ValidationSeverity.ERROR,
                        "JavaScript syntax error",
                        syntaxErr
                    )
                }

                // Scan require() and ES imports across server.js
                val referencedModules = linkedSetOf<String>()
                REQUIRE_REGEX.findAll(serverCode).forEach { referencedModules += it.groupValues[1].trim() }
                IMPORT_FROM_REGEX.findAll(serverCode).forEach { referencedModules += it.groupValues[1].trim() }

                referencedModules.forEach { mod ->
                    detectedModules += mod
                    if (mod.startsWith("./") || mod.startsWith("../")) {
                        val candidateJs = resolveSafeChild(projectDir, if (mod.endsWith(".js") || mod.endsWith(".json")) mod else "$mod.js")
                        val candidateIndex = resolveSafeChild(projectDir, "$mod/index.js")
                        if ((candidateJs == null || !candidateJs.exists()) && (candidateIndex == null || !candidateIndex.exists())) {
                            unsupportedModules += mod
                            issues += ValidationIssue(
                                ValidationSeverity.ERROR,
                                "Missing local module '$mod'",
                                "server.js imports '$mod', but no matching file exists in the project directory."
                            )
                        }
                    } else if (mod !in SUPPORTED_BUILTIN_MODULES) {
                        val pkgName = if (mod.startsWith("@")) {
                            mod.split("/").take(2).joinToString("/")
                        } else {
                            mod.substringBefore("/")
                        }
                        val nodeModulesDir = File(projectDir, "node_modules/$pkgName")
                        if (!nodeModulesDir.exists() || !nodeModulesDir.isDirectory) {
                            unsupportedModules += mod
                            issues += ValidationIssue(
                                ValidationSeverity.ERROR,
                                "Missing dependency '$mod'",
                                "Module '$mod' is not built into the embedded runtime and is not bundled in node_modules/. Include pure-JS packages in node_modules/ or rewrite using supported http/ws modules."
                            )
                        } else {
                            issues += ValidationIssue(
                                ValidationSeverity.INFO,
                                "Bundled package '$pkgName'",
                                "Found local node_modules/$pkgName. Native C++ addons (.node) are not supported; pure JS packages can run."
                            )
                        }
                    }
                }
            }
        }

        val packageJson = File(projectDir, "package.json")
        if (packageJson.exists() && packageJson.isFile) {
            try {
                val json = JSONObject(packageJson.readText(Charsets.UTF_8))
                val deps = json.optJSONObject("dependencies")
                if (deps != null) {
                    val keys = deps.keys()
                    while (keys.hasNext()) {
                        val dep = keys.next()
                        if (dep !in SUPPORTED_BUILTIN_MODULES) {
                            val bundled = File(projectDir, "node_modules/$dep").exists()
                            if (!bundled && dep !in unsupportedModules) {
                                unsupportedModules += dep
                                issues += ValidationIssue(
                                    ValidationSeverity.WARNING,
                                    "Unbundled package.json dependency '$dep'",
                                    "package.json lists '$dep' (${deps.optString(dep)}), which is not in node_modules/ and not built-in. Offline installation is disabled."
                                )
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                issues += ValidationIssue(
                    ValidationSeverity.WARNING,
                    "Invalid package.json",
                    "Could not parse package.json: ${e.message}"
                )
            }
        }

        val hasErrors = issues.any { it.severity == ValidationSeverity.ERROR }
        if (!hasErrors) {
            issues += ValidationIssue(
                ValidationSeverity.INFO,
                "Project ready for LAN hosting",
                "HTML entry and JavaScript server passed structural and dependency checks."
            )
        }

        return ProjectValidationResult(
            isCompatible = !hasErrors,
            hasHtmlEntry = hasHtml,
            hasServerJs = hasServer,
            detectedModules = detectedModules.toList(),
            unsupportedModules = unsupportedModules.toList(),
            missingAssets = missingAssets,
            syntaxWarnings = syntaxWarnings,
            issues = issues
        )
    }

    fun computeFileSha256(file: File): String? {
        if (!file.exists() || !file.isFile) return null
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun resolveSafeChild(root: File, relativePath: String): File? {
        val cleaned = relativePath.trim().trimStart('/')
        if (cleaned.isEmpty()) return null
        val rootCanonical = root.canonicalFile
        val target = File(rootCanonical, cleaned).canonicalFile
        return if (target.path == rootCanonical.path || target.path.startsWith(rootCanonical.path + File.separator)) {
            target
        } else {
            null
        }
    }

    private fun isLocalAssetRef(ref: String): Boolean {
        if (ref.isBlank()) return false
        val lower = ref.lowercase()
        return !lower.startsWith("http://") &&
            !lower.startsWith("https://") &&
            !lower.startsWith("ws://") &&
            !lower.startsWith("wss://") &&
            !lower.startsWith("data:") &&
            !lower.startsWith("blob:") &&
            !lower.startsWith("javascript:") &&
            !lower.startsWith("#") &&
            !lower.startsWith("//")
    }

    /**
     * Lightweight lexical balance check for braces, parentheses, brackets, and unclosed strings.
     * Respects single-line/multi-line comments and string/template literals.
     */
    fun checkBasicJsSyntax(code: String): String? {
        val stack = ArrayDeque<Pair<Char, Int>>()
        var i = 0
        var line = 1
        var inSingleQuote = false
        var inDoubleQuote = false
        var inTemplate = false
        var inLineComment = false
        var inBlockComment = false
        var escaped = false

        while (i < code.length) {
            val c = code[i]
            val next = if (i + 1 < code.length) code[i + 1] else '\u0000'
            if (c == '\n') {
                line++
                inLineComment = false
                if (inSingleQuote || inDoubleQuote) {
                    return "Unclosed string literal near line ${line - 1}"
                }
                i++
                continue
            }

            if (inLineComment) {
                i++
                continue
            }
            if (inBlockComment) {
                if (c == '*' && next == '/') {
                    inBlockComment = false
                    i += 2
                    continue
                }
                i++
                continue
            }

            if (inSingleQuote) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '\'') inSingleQuote = false
                i++
                continue
            }
            if (inDoubleQuote) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') inDoubleQuote = false
                i++
                continue
            }
            if (inTemplate) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '`') inTemplate = false
                i++
                continue
            }

            when {
                c == '/' && next == '/' -> {
                    inLineComment = true
                    i += 2
                }
                c == '/' && next == '*' -> {
                    inBlockComment = true
                    i += 2
                }
                c == '\'' -> {
                    inSingleQuote = true
                    i++
                }
                c == '"' -> {
                    inDoubleQuote = true
                    i++
                }
                c == '`' -> {
                    inTemplate = true
                    i++
                }
                c == '{' || c == '(' || c == '[' -> {
                    stack.addLast(c to line)
                    i++
                }
                c == '}' || c == ')' || c == ']' -> {
                    val expected = when (c) {
                        '}' -> '{'
                        ')' -> '('
                        else -> '['
                    }
                    if (stack.isEmpty() || stack.last().first != expected) {
                        return "Unexpected '$c' at line $line"
                    }
                    stack.removeLast()
                    i++
                }
                else -> i++
            }
        }

        if (inBlockComment) return "Unclosed block comment /* ... */"
        if (inSingleQuote || inDoubleQuote || inTemplate) return "Unclosed string or template literal at end of file"
        if (stack.isNotEmpty()) {
            val (unclosed, openLine) = stack.last()
            return "Unclosed '$unclosed' opened at line $openLine"
        }
        return null
    }
}

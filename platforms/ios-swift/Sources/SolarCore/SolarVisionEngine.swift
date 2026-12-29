// Solar for iOS 1.0.0 — image & file intelligence (Solar Android 3.4.0 VisionEngine / FileIntelligence):
//  • On-device Apple Vision: VNRecognizeTextRequest OCR (Latin + Persian/Arabic), VNClassifyImageRequest
//    labels, VNDetectBarcodesRequest QR/barcodes, VNDetectFaceRectanglesRequest face count.
//  • Cloud vision cascade (OVH Qwen3-VL / Qwen3.8 / Nemotron omni / Qwen2.5-VL + Kilo OpenRouter).
//  • PDFKit page-by-page PDF text.
//  • ZIP reader (stored + deflate) powering DOCX / XLSX / PPTX text extraction.
//  • Plain-text, CSV, JSON, XML, SVG, HTML and 30+ code formats.
import Foundation
import Vision
import PDFKit
import Compression

public struct VisionReport: Codable, Equatable, Sendable {
    public var ocrText: String = ""
    public var labels: [String] = []
    public var barcodes: [String] = []
    public var faces: Int = 0
    public var cloudText: String = ""

    public init(ocrText: String = "", labels: [String] = [], barcodes: [String] = [], faces: Int = 0, cloudText: String = "") {
        self.ocrText = ocrText
        self.labels = labels
        self.barcodes = barcodes
        self.faces = faces
        self.cloudText = cloudText
    }

    public var hasAnySignal: Bool {
        !ocrText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || !labels.isEmpty || !barcodes.isEmpty || !cloudText.isEmpty
    }

    /// Protected grounding block injected ahead of the user's message for the AI.
    public var groundingBlock: String {
        var lines: [String] = ["[Visual analysis — attached image]"]
        if !cloudText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            lines.append("Description: \(cloudText.trimmingCharacters(in: .whitespacesAndNewlines))")
        }
        if !labels.isEmpty { lines.append("On-device labels: \(labels.joined(separator: ", "))") }
        if !ocrText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            lines.append("Text seen in the image (OCR):\n\(TextUtil.truncate(ocrText, 1800, ellipsis: false))")
        }
        if !barcodes.isEmpty { lines.append("Barcodes / QR: \(barcodes.joined(separator: ", "))") }
        if faces > 0 { lines.append("Faces detected: \(faces)") }
        return lines.joined(separator: "\n")
    }
}

public struct FileExtraction: Codable, Equatable, Sendable {
    public var name: String
    public var kind: String       // "pdf" | "docx" | "xlsx" | "pptx" | "zip" | "text" | "code" | "data" | "html" | "unknown"
    public var text: String
    public var pageCount: Int
    public var entryNames: [String]
    public var byteSize: Int

    /// Protected grounding block for the AI.
    public var groundingBlock: String {
        var lines: [String] = ["[Attached file — \(name) (\(kind)\(pageCount > 1 ? ", \(pageCount) pages" : ""), \(byteSize) bytes)]"]
        if !entryNames.isEmpty { lines.append("Archive entries: \(entryNames.prefix(40).joined(separator: ", "))") }
        let body = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if !body.isEmpty { lines.append(TextUtil.truncate(body, 12000, ellipsis: false)) }
        return lines.joined(separator: "\n")
    }
}

public enum SolarVisionEngine {

    public static let attachmentBudget = 14_000
    public static let maxOCRChars = 6_000

    // MARK: - Cloud vision cascade

    public struct CloudEndpoint: Sendable {
        public let id: String
        public let url: String
        public let model: String
        public let maxTokens: Int
        public let timeoutMs: Int
    }

    public static let cloudEndpoints: [CloudEndpoint] = [
        CloudEndpoint(id: "v-ovh-qv", url: SolarRoutes.ovhUrl, model: "qwen3-vl-30b-a3b", maxTokens: 900, timeoutMs: 16000),
        CloudEndpoint(id: "v-k1-or", url: SolarRoutes.kiloUrl, model: "openrouter/free", maxTokens: 900, timeoutMs: 14000),
        CloudEndpoint(id: "v-ovh-q38", url: SolarRoutes.ovhUrl, model: "Qwen3.8-27B", maxTokens: 900, timeoutMs: 16000),
        CloudEndpoint(id: "v-ovh-nom", url: SolarRoutes.ovhUrl, model: "nemotron3-omni-30b", maxTokens: 900, timeoutMs: 16000),
        CloudEndpoint(id: "v-ovh-q25", url: SolarRoutes.ovhUrl, model: "Qwen2.5-VL-72B-Instruct", maxTokens: 900, timeoutMs: 16000),
        CloudEndpoint(id: "v-k2-or", url: "https://ai-gateway.kilo.ai/api/v1/chat/completions", model: "openrouter/free", maxTokens: 900, timeoutMs: 14000)
    ]

    public static let defaultVisionPrompt = "Describe this image accurately in a short paragraph: the main subject, setting, colors, any visible text, and mood."

    // MARK: - Image analysis (on-device + cloud)

    /// Runs Apple Vision OCR, image classification, barcode and face detection on-device, then
    /// fuses an optional cloud description into one VisionReport.
    public static func analyzeImage(data: Data, mimeType: String = "image/jpeg", prompt: String? = nil,
                                    useCloud: Bool = true) async -> VisionReport {
        var report = VisionReport()
        if data.isEmpty { return report }

        // ---- On-device Apple Vision (best effort; each request isolated) ----
        let handler = VNImageRequestHandler(data: data, options: [:])

        let ocr = VNRecognizeTextRequest()
        ocr.recognitionLevel = .accurate
        ocr.usesLanguageCorrection = true
        ocr.automaticallyDetectsLanguage = true
        ocr.recognitionLanguages = ["en-US", "fa-IR", "ar-SA"]

        let classify = VNClassifyImageRequest()
        let barcodes = VNDetectBarcodesRequest()
        let faces = VNDetectFaceRectanglesRequest()

        do {
            try handler.perform([ocr, classify, barcodes, faces])
        } catch {
            // Retry the OCR alone — one unsupported request must never sink the rest.
            do {
                let ocrOnly = VNRecognizeTextRequest()
                ocrOnly.recognitionLevel = .accurate
                try VNImageRequestHandler(data: data, options: [:]).perform([ocrOnly])
                report.ocrText = extractOCR(ocrOnly)
            } catch { /* leave empty */ }
        }

        if report.ocrText.isEmpty {
            report.ocrText = extractOCR(ocr)
        }
        report.labels = (classify.results ?? [])
            .filter { $0.confidence >= 0.30 }
            .prefix(8)
            .map { $0.identifier.replacingOccurrences(of: "_", with: " ") }
        report.barcodes = (barcodes.results ?? []).compactMap { $0.payloadStringValue }.filter { !$0.isEmpty }
        report.faces = (faces.results ?? []).count

        // ---- Cloud vision cascade ----
        if useCloud, !mimeType.lowercased().isEmpty, mimeType.lowercased().hasPrefix("image/") {
            let p = (prompt?.trimmingCharacters(in: .whitespacesAndNewlines)).flatMap { $0.isEmpty ? nil : $0 } ?? defaultVisionPrompt
            if let cloud = await cloudDescribe(imageData: data, mimeType: mimeType, prompt: TextUtil.truncate(p, 960)) {
                report.cloudText = cloud
            }
        }
        return report
    }

    private static func extractOCR(_ request: VNRecognizeTextRequest) -> String {
        let lines = (request.results ?? []).compactMap { obs -> String? in
            obs.topCandidates(1).first?.string.trimmingCharacters(in: .whitespacesAndNewlines)
        }.filter { !$0.isEmpty }
        return String(lines.joined(separator: "\n").prefix(maxOCRChars))
    }

    private static func cloudDescribe(imageData: Data, mimeType: String, prompt: String) async -> String? {
        let dataUrl = "data:\(mimeType);base64,\(imageData.base64EncodedString())"
        let session: URLSession = {
            let config = URLSessionConfiguration.ephemeral
            config.timeoutIntervalForRequest = 16
            config.timeoutIntervalForResource = 24
            config.httpAdditionalHeaders = ["User-Agent": "Solar/1.0.0 (iOS)"]
            return URLSession(configuration: config)
        }()
        for ep in cloudEndpoints {
            let body: [String: Any] = [
                "model": ep.model,
                "max_tokens": ep.maxTokens,
                "temperature": 0.2,
                "messages": [[
                    "role": "user",
                    "content": [
                        ["type": "text", "text": prompt],
                        ["type": "image_url", "image_url": ["url": dataUrl]]
                    ] as [[String: Any]]
                ] as [String: Any]]
            ]
            guard let payload = try? JSONSerialization.data(withJSONObject: body), let url = URL(string: ep.url) else { continue }
            var request = URLRequest(url: url)
            request.httpMethod = "POST"
            request.timeoutInterval = TimeInterval(ep.timeoutMs) / 1000.0
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.setValue("application/json", forHTTPHeaderField: "Accept")
            request.httpBody = payload
            do {
                let (data, response) = try await session.data(for: request)
                guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else { continue }
                guard let raw = TextUtil.decodeText(data) else { continue }
                let parsed = SolarReplyParser.parse(raw)
                let clean = SolarSanitizer.sanitize(parsed.content)
                if clean.count >= 12 { return String(clean.prefix(4000)) }
            } catch {
                continue
            }
        }
        return nil
    }

    // MARK: - File extraction

    private static let codeExtensions: Set<String> = [
        "swift", "kt", "kts", "java", "py", "rb", "js", "mjs", "cjs", "ts", "tsx", "jsx", "c", "h", "cc", "cpp", "hpp",
        "cs", "go", "rs", "php", "sh", "bash", "zsh", "fish", "sql", "dart", "lua", "r", "pl", "scala", "groovy", "m",
        "mm", "vb", "asm", "toml", "gradle", "cmake", "makefile", "dockerfile"
    ]
    private static let textExtensions: Set<String> = [
        "txt", "md", "markdown", "csv", "tsv", "json", "jsonl", "xml", "yaml", "yml", "ini", "cfg", "conf", "log",
        "srt", "vtt", "rtf"
    ]
    private static let dataExtensions: Set<String> = ["csv", "tsv", "json", "jsonl", "yaml", "yml", "xml"]

    /// Extracts readable text from any attached file by format (PDF, DOCX/XLSX/PPTX, ZIP, text/code/data/HTML).
    public static func extractFile(data: Data, name: String) -> FileExtraction {
        let ext = (name as NSString).pathExtension.lowercased()
        let base = FileExtraction(name: name, kind: "unknown", text: "", pageCount: 0, entryNames: [], byteSize: data.count)

        switch ext {
        case "pdf":
            var e = base
            e.kind = "pdf"
            let doc = PDFDocument(data: data)
            e.pageCount = doc?.pageCount ?? 0
            var pages: [String] = []
            if let doc {
                let limit = min(doc.pageCount, 40)
                for i in 0..<limit {
                    let pageText = doc.page(at: i)?.string?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                    if !pageText.isEmpty { pages.append("[Page \(i + 1)]\n\(pageText)") }
                }
            }
            e.text = pages.joined(separator: "\n\n")
            return e

        case "docx", "xlsx", "pptx", "odt", "epub", "jar", "apk", "zip":
            var e = base
            e.kind = ext == "zip" ? "zip" : ext
            let entries = ZipReader.unzip(data)
            e.entryNames = entries.map(\.name)
            var text = structuredArchiveText(ext: ext, entries: entries)
            if text.isEmpty, ext == "zip" || ext == "jar" || ext == "apk" {
                // Summarize the archive listing plus small text members.
                var parts: [String] = ["\(entries.count) files in archive"]
                for entry in entries.prefix(12) where entry.data.count < 20000 && isTextExtension((entry.name as NSString).pathExtension.lowercased()) {
                    if let s = TextUtil.decodeText(entry.data) {
                        parts.append("— \(entry.name) —\n\(TextUtil.truncate(s, 800, ellipsis: false))")
                    }
                }
                text = parts.joined(separator: "\n")
            }
            e.text = text
            return e

        case "html", "htm":
            var e = base
            e.kind = "html"
            e.text = TextUtil.stripHTML(TextUtil.decodeText(data) ?? "")
            return e

        case "svg":
            var e = base
            e.kind = "code"
            e.text = TextUtil.decodeText(data) ?? ""
            return e

        default:
            if textExtensions.contains(ext) || codeExtensions.contains(ext) || ext.isEmpty {
                var e = base
                e.kind = dataExtensions.contains(ext) ? "data" : (codeExtensions.contains(ext) ? "code" : "text")
                let decoded = TextUtil.decodeText(data) ?? ""
                let looksBinary = data.prefix(512).contains(0)
                e.text = looksBinary ? "" : decoded
                return e
            }
            return base
        }
    }

    private static func isTextExtension(_ ext: String) -> Bool {
        textExtensions.contains(ext) || codeExtensions.contains(ext)
    }

    /// DOCX (word/document.xml), XLSX (sharedStrings + sheets), PPTX (slides) → plain text.
    private static func structuredArchiveText(ext: String, entries: [(name: String, data: Data)]) -> String {
        func xmlText(_ entry: (name: String, data: Data), breaks: Bool) -> String {
            guard let xml = TextUtil.decodeText(entry.data) else { return "" }
            var s = xml
            if breaks {
                s = s.replacingOccurrences(of: "(?i)</w:p>|</a:p>|</row>|</table:table-cell>", with: "\n", options: .regularExpression)
                s = s.replacingOccurrences(of: "(?i)<w:tab[^>]*/>|</w:tc>", with: "\t", options: .regularExpression)
            }
            if entry.name.lowercased().hasSuffix(".xml") { s = s.replacingOccurrences(of: "<\\?xml[^>]*\\?>", with: "", options: .regularExpression) }
            s = s.replacingOccurrences(of: "(?s)<[^>]+>", with: "", options: .regularExpression)
            s = TextUtil.decodeEntities(s)
            s = s.replacingOccurrences(of: "[ \\t]+", with: " ", options: .regularExpression)
            s = s.replacingOccurrences(of: "\\n\\s*\\n+", with: "\n", options: .regularExpression)
            return s.trimmingCharacters(in: .whitespacesAndNewlines)
        }

        switch ext {
        case "docx", "odt", "epub":
            let main = entries.first { $0.name == "word/document.xml" } ?? entries.first { $0.name.hasSuffix("content.xml") } ?? entries.first { $0.name.hasSuffix(".xhtml") || $0.name.hasSuffix(".html") }
            guard let main else { return "" }
            return xmlText(main, breaks: true)

        case "xlsx":
            // Shared strings table + every sheet.
            var shared: [String] = []
            if let ss = entries.first(where: { $0.name == "xl/sharedStrings.xml" }) {
                let xml = TextUtil.decodeText(ss.data) ?? ""
                if let rx = try? NSRegularExpression(pattern: "(?s)<si\\b[^>]*>(.*?)</si>", options: [.caseInsensitive]) {
                    let ns = xml as NSString
                    for m in rx.matches(in: xml, options: [], range: NSRange(location: 0, length: ns.length)) {
                        let block = ns.substring(with: m.range(at: 1))
                        shared.append(TextUtil.decodeEntities(block.replacingOccurrences(of: "(?s)<[^>]+>", with: "", options: .regularExpression)))
                    }
                }
            }
            var out: [String] = []
            let sheets = entries.filter { $0.name.hasPrefix("xl/worksheets/sheet") && $0.name.hasSuffix(".xml") }.sorted { $0.name < $1.name }
            for sheet in sheets.prefix(8) {
                let xml = TextUtil.decodeText(sheet.data) ?? ""
                var rows: [String] = []
                if let rowRx = try? NSRegularExpression(pattern: "(?s)<row\\b[^>]*>(.*?)</row>", options: [.caseInsensitive]),
                   let cellRx = try? NSRegularExpression(pattern: "(?s)<c\\b([^>]*)>(.*?)</c>", options: [.caseInsensitive]) {
                    let ns = xml as NSString
                    for rm in rowRx.matches(in: xml, options: [], range: NSRange(location: 0, length: ns.length)) {
                        let rowBlock = ns.substring(with: rm.range(at: 1))
                        let rns = rowBlock as NSString
                        var cells: [String] = []
                        for cm in cellRx.matches(in: rowBlock, options: [], range: NSRange(location: 0, length: rns.length)) {
                            let attrs = rns.substring(with: cm.range(at: 1))
                            let inner = rns.substring(with: cm.range(at: 2))
                            let v = inner.replacingOccurrences(of: "(?s)<[^>]+>", with: "", options: .regularExpression).trimmingCharacters(in: .whitespacesAndNewlines)
                            if attrs.contains("t=\"s\""), let idx = Int(v), idx >= 0, idx < shared.count {
                                cells.append(shared[idx])
                            } else {
                                cells.append(TextUtil.decodeEntities(v))
                            }
                        }
                        if cells.contains(where: { !$0.isEmpty }) { rows.append(cells.joined(separator: "\t")) }
                    }
                }
                if !rows.isEmpty { out.append("[\(sheet.name.replacingOccurrences(of: "xl/worksheets/", with: ""))]\n" + rows.prefix(120).joined(separator: "\n")) }
            }
            return out.joined(separator: "\n\n")

        case "pptx":
            let slides = entries.filter { $0.name.hasPrefix("ppt/slides/slide") && $0.name.hasSuffix(".xml") }.sorted { $0.name < $1.name }
            var out: [String] = []
            for (i, slide) in slides.prefix(30).enumerated() {
                let t = xmlText(slide, breaks: true)
                if !t.isEmpty { out.append("[Slide \(i + 1)]\n\(t)") }
            }
            return out.joined(separator: "\n\n")

        default:
            return ""
        }
    }

    /// Concatenates attachment grounding blocks inside the shared 14,000-character budget.
    public static func attachmentBlocks(_ blocks: [String]) -> String {
        var out: [String] = []
        var used = 0
        for b in blocks {
            let remaining = attachmentBudget - used
            if remaining < 200 { break }
            let piece = b.count > remaining ? String(b.prefix(remaining)) : b
            out.append(piece)
            used += piece.count
        }
        return out.joined(separator: "\n\n")
    }
}

// MARK: - ZIP reader (stored + deflate via Compression)

public enum ZipReader {

    public struct Entry: Sendable {
        public let name: String
        public let data: Data
    }

    public static func unzip(_ archive: Data) -> [Entry] {
        let bytes = [UInt8](archive)
        guard bytes.count > 22 else { return [] }
        // Locate End of Central Directory (scan backwards for signature 0x06054b50).
        var eocd = -1
        let minPos = max(0, bytes.count - 65_557)
        var i = bytes.count - 22
        while i >= minPos {
            if bytes[i] == 0x50 && bytes[i + 1] == 0x4B && bytes[i + 2] == 0x05 && bytes[i + 3] == 0x06 { eocd = i; break }
            i -= 1
        }
        guard eocd >= 0, eocd + 22 <= bytes.count else { return [] }
        let cdCount = Int(le16(bytes, eocd + 10))
        let cdOffset = Int(le32(bytes, eocd + 16))
        guard cdOffset >= 0, cdOffset < bytes.count else { return [] }
        var entries: [Entry] = []
        var p = cdOffset
        var count = 0
        while count < cdCount && p + 46 <= bytes.count {
            guard le32(bytes, p) == 0x02014b50 else { break }
            let method = Int(le16(bytes, p + 10))
            let compressedSize = Int(le32(bytes, p + 20))
            let uncompressedSize = Int(le32(bytes, p + 24))
            let nameLen = Int(le16(bytes, p + 28))
            let extraLen = Int(le16(bytes, p + 30))
            let commentLen = Int(le16(bytes, p + 32))
            let localOffset = Int(le32(bytes, p + 42))
            guard p + 46 + nameLen <= bytes.count else { break }
            let name = String(bytes: bytes[(p + 46)..<(p + 46 + nameLen)], encoding: .utf8) ?? ""
            p += 46 + nameLen + extraLen + commentLen
            count += 1
            if name.isEmpty || name.hasSuffix("/") { continue }
            if entries.count >= 400 { continue }
            guard localOffset >= 0, localOffset + 30 <= bytes.count, le32(bytes, localOffset) == 0x04034b50 else { continue }
            let localNameLen = Int(le16(bytes, localOffset + 26))
            let localExtraLen = Int(le16(bytes, localOffset + 28))
            let dataStart = localOffset + 30 + localNameLen + localExtraLen
            guard dataStart >= 0, dataStart + compressedSize <= bytes.count else { continue }
            let raw = Array(bytes[dataStart..<(dataStart + compressedSize)])
            var out: Data?
            if method == 0 {
                out = Data(raw)
            } else if method == 8 {
                out = inflateRaw(raw, expectedSize: uncompressedSize)
            }
            if let out { entries.append(Entry(name: name, data: out)) }
        }
        return entries
    }

    private static func le16(_ b: [UInt8], _ o: Int) -> UInt16 {
        guard o + 1 < b.count else { return 0 }
        return UInt16(b[o]) | (UInt16(b[o + 1]) << 8)
    }

    private static func le32(_ b: [UInt8], _ o: Int) -> UInt32 {
        guard o + 3 < b.count else { return 0 }
        return UInt32(b[o]) | (UInt32(b[o + 1]) << 8) | (UInt32(b[o + 2]) << 16) | (UInt32(b[o + 3]) << 24)
    }

    /// Raw DEFLATE inflate using Apple's Compression framework (COMPRESSION_ZLIB == raw deflate).
    private static func inflateRaw(_ input: [UInt8], expectedSize: Int) -> Data? {
        let cap = max(expectedSize, 64 * 1024)
        var dst = [UInt8](repeating: 0, count: min(cap, 16 * 1024 * 1024))
        let written = input.withUnsafeBufferPointer { srcPointer -> Int in
            dst.withUnsafeMutableBufferPointer { dstPointer -> Int in
                guard let src = srcPointer.baseAddress, let out = dstPointer.baseAddress else { return 0 }
                return compression_decode_buffer(out, dstPointer.count, src, input.count, nil, COMPRESSION_ZLIB)
            }
        }
        if written > 0 { return Data(dst.prefix(written)) }
        // Retry with a single large buffer if the declared size underestimated.
        let big = max(cap * 4, 4 * 1024 * 1024)
        dst = [UInt8](repeating: 0, count: min(big, 32 * 1024 * 1024))
        let written2 = input.withUnsafeBufferPointer { srcPointer -> Int in
            dst.withUnsafeMutableBufferPointer { dstPointer -> Int in
                guard let src = srcPointer.baseAddress, let out = dstPointer.baseAddress else { return 0 }
                return compression_decode_buffer(out, dstPointer.count, src, input.count, nil, COMPRESSION_ZLIB)
            }
        }
        return written2 > 0 ? Data(dst.prefix(written2)) : nil
    }
}

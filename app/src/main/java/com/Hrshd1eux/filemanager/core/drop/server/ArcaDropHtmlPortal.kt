package com.Hrshd1eux.filemanager.core.drop.server

import com.Hrshd1eux.filemanager.core.drop.model.DropTransferItem
import com.Hrshd1eux.filemanager.core.storage.util.FileFormatter

/**
 * Generates ARCA Drop's light-theme browser web UI and inline vector SVG logo/favicon.
 */
object ArcaDropHtmlPortal {

    val ARCA_LOGO_PNG_BYTES: ByteArray? = runCatching {
        ArcaDropHtmlPortal::class.java.getResourceAsStream("/arca_logo.png")?.use { it.readBytes() }
    }.getOrNull()

    /**
     * Fallback vector artwork mirroring ARCA's zippered folder + security shield emblem.
     */
    val ARCA_LOGO_SVG = """
        <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" width="40" height="40" role="img" aria-label="ARCA Logo">
          <rect width="108" height="108" rx="24" fill="#FFFFFF"/>
          <path fill="#1565D8" d="M18,28h22l8,8h42c5.5,0 10,4.5 10,10v36c0,5.5 -4.5,10 -10,10H18c-5.5,0 -10,-4.5 -10,-10V38c0,-5.5 4.5,-10 10,-10z"/>
          <rect x="40" y="36" width="8" height="36" rx="2" fill="#FFFFFF"/>
          <path fill="#1E8E3E" stroke="#FFFFFF" stroke-width="3" d="M74,48l18,8v13c0,11 -8,20 -18,24c-10,-4 -18,-13 -18,-24V56z"/>
          <rect x="67" y="67" width="14" height="11" rx="2" fill="#FFFFFF"/>
          <path fill="none" stroke="#FFFFFF" stroke-width="2.6" d="M70,67v-4a4,4 0 0 1 8,0v4"/>
        </svg>
    """.trimIndent()

    val ARCA_FAVICON_BYTES: ByteArray = ARCA_LOGO_SVG.toByteArray(Charsets.UTF_8)

    private val ARCA_BRAND_MARKUP = """
        <img src="/arca-logo.png" alt="ARCA Logo" width="40" height="40" style="width:40px;height:40px;border-radius:10px;object-fit:contain;display:block;flex-shrink:0;" />
    """.trimIndent()

    fun escapeHtml(raw: String): String {
        val sb = StringBuilder(raw.length + 16)
        for (ch in raw) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&#39;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun renderPinGateHtml(errorMessage: String? = null): String {
        val errorBanner = if (!errorMessage.isNullOrBlank()) {
            """<div class="alert">${escapeHtml(errorMessage)}</div>"""
        } else {
            ""
        }

        return """
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>ARCA Drop — Enter PIN</title>
  <link rel="icon" type="image/png" href="/favicon.png" />
  <link rel="shortcut icon" href="/favicon.ico" />
  <link rel="apple-touch-icon" href="/arca-logo.png" />
  <style>
    :root {
      color-scheme: light;
      --bg: #F8FAFC;
      --surface: #FFFFFF;
      --border: #E2E8F0;
      --text: #0F172A;
      --muted: #64748B;
      --accent: #3B82F6;
      --accent-hover: #2563EB;
      --danger-bg: #FEF2F2;
      --danger-text: #B91C1C;
      --danger-border: #FECACA;
    }
    * { box-sizing: border-box; }
    body {
      margin: 0;
      min-height: 100vh;
      display: flex;
      align-items: center;
      justify-content: center;
      padding: 20px;
      background: var(--bg);
      color: var(--text);
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Inter, sans-serif;
    }
    .card {
      width: 100%;
      max-width: 400px;
      background: var(--surface);
      border: 1px solid var(--border);
      border-radius: 16px;
      padding: 28px 24px;
      box-shadow: 0 10px 30px rgba(15, 23, 42, 0.06);
      text-align: center;
    }
    .brand {
      display: inline-flex;
      align-items: center;
      gap: 12px;
      margin-bottom: 14px;
    }
    .brand-title {
      font-size: 1.35rem;
      font-weight: 700;
      letter-spacing: -0.02em;
    }
    p {
      margin: 0 0 18px;
      color: var(--muted);
      font-size: 0.94rem;
      line-height: 1.5;
    }
    .alert {
      background: var(--danger-bg);
      color: var(--danger-text);
      border: 1px solid var(--danger-border);
      border-radius: 10px;
      padding: 10px 12px;
      margin-bottom: 14px;
      font-size: 0.88rem;
      font-weight: 500;
    }
    input[type="text"] {
      width: 100%;
      padding: 12px 14px;
      font-size: 1.35rem;
      font-weight: 700;
      letter-spacing: 0.35em;
      text-align: center;
      border-radius: 10px;
      border: 1px solid var(--border);
      background: #F8FAFC;
      color: var(--text);
      outline: none;
      margin-bottom: 14px;
    }
    input[type="text"]:focus {
      border-color: var(--accent);
      background: #FFFFFF;
      box-shadow: 0 0 0 3px rgba(59, 130, 246, 0.15);
    }
    button {
      width: 100%;
      padding: 12px 16px;
      border: none;
      border-radius: 10px;
      background: var(--accent);
      color: #FFFFFF;
      font-size: 0.96rem;
      font-weight: 600;
      cursor: pointer;
    }
    button:hover { background: var(--accent-hover); }
    .foot {
      margin-top: 16px;
      font-size: 0.8rem;
      color: var(--muted);
    }
  </style>
</head>
<body>
  <main class="card">
    <div class="brand">
      $ARCA_BRAND_MARKUP
      <span class="brand-title">ARCA Drop</span>
    </div>
    <p>Enter the 6-digit PIN shown on your Android device to connect over local Wi-Fi.</p>
    $errorBanner
    <form method="GET" action="/">
      <input type="text" name="pin" inputmode="numeric" pattern="[0-9]{6}" maxlength="6" placeholder="000000" autofocus required />
      <button type="submit">Unlock Transfer Portal</button>
    </form>
    <div class="foot">Direct peer-to-peer LAN transfer • Zero cloud</div>
  </main>
</body>
</html>
        """.trimIndent()
    }

    fun renderPortalHtml(
        items: List<DropTransferItem>,
        sharedText: String?,
        receiveFolderName: String,
        pinToken: String
    ): String {
        val totalSize = items.sumOf { it.size.coerceAtLeast(0L) }
        val escapedPin = escapeHtml(pinToken)
        val escapedFolder = escapeHtml(receiveFolderName)
        val initialSharedTextJson = if (sharedText != null) "\"${escapeJson(sharedText)}\"" else "null"

        val textSection = if (!sharedText.isNullOrBlank()) {
            val escapedText = escapeHtml(sharedText)
            """
            <section class="card">
              <div class="section-head">
                <div>
                  <h2>Shared Text from Phone</h2>
                  <p class="sub">Copy links, notes, or commands directly to your clipboard</p>
                </div>
                <button type="button" class="btn btn-secondary" onclick="copySharedText()">Copy Text</button>
              </div>
              <pre id="sharedTextBox" class="text-box">$escapedText</pre>
            </section>
            """.trimIndent()
        } else {
            ""
        }

        val itemsJson = buildString {
            append('[')
            items.forEachIndexed { idx, item ->
                if (idx > 0) append(',')
                append('{')
                append("\"id\":\"").append(escapeJson(item.id)).append("\",")
                append("\"name\":\"").append(escapeJson(item.name)).append("\",")
                append("\"rel\":\"").append(escapeJson(item.relativePath)).append("\",")
                append("\"mime\":\"").append(escapeJson(item.mimeType)).append("\",")
                append("\"size\":").append(item.size).append(',')
                append("\"sizeText\":\"").append(escapeJson(FileFormatter.formatFileSize(item.size))).append('"')
                append('}')
            }
            append(']')
        }

        return """
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>ARCA Drop — Local Wi-Fi File Transfer</title>
  <link rel="icon" type="image/png" href="/favicon.png" />
  <link rel="shortcut icon" href="/favicon.ico" />
  <link rel="apple-touch-icon" href="/arca-logo.png" />
  <style>
    :root {
      color-scheme: light;
      --bg: #F8FAFC;
      --surface: #FFFFFF;
      --surface-alt: #F1F5F9;
      --border: #E2E8F0;
      --text: #0F172A;
      --muted: #64748B;
      --accent: #3B82F6;
      --accent-soft: #EFF6FF;
      --accent-hover: #2563EB;
      --success: #16A34A;
      --success-soft: #F0FDF4;
      --danger: #DC2626;
    }
    * { box-sizing: border-box; }
    body {
      margin: 0;
      background: var(--bg);
      color: var(--text);
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Inter, sans-serif;
      line-height: 1.45;
    }
    .topbar {
      background: var(--surface);
      border-bottom: 1px solid var(--border);
      position: sticky;
      top: 0;
      z-index: 20;
    }
    .topbar-inner {
      max-width: 1080px;
      margin: 0 auto;
      padding: 12px 20px;
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 12px;
      flex-wrap: wrap;
    }
    .brand {
      display: flex;
      align-items: center;
      gap: 12px;
    }
    .brand-name {
      font-size: 1.15rem;
      font-weight: 700;
      letter-spacing: -0.02em;
    }
    .brand-sub {
      font-size: 0.8rem;
      color: var(--muted);
    }
    .pill {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      background: var(--surface-alt);
      border: 1px solid var(--border);
      border-radius: 999px;
      padding: 6px 12px;
      font-size: 0.82rem;
      font-weight: 600;
      color: var(--text);
    }
    .dot {
      width: 8px;
      height: 8px;
      border-radius: 999px;
      background: var(--success);
    }
    .container {
      max-width: 1080px;
      margin: 0 auto;
      padding: 20px;
      display: flex;
      flex-direction: column;
      gap: 16px;
    }
    .card {
      background: var(--surface);
      border: 1px solid var(--border);
      border-radius: 14px;
      padding: 18px 20px;
      box-shadow: 0 1px 2px rgba(15, 23, 42, 0.03);
    }
    .section-head {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 12px;
      flex-wrap: wrap;
      margin-bottom: 14px;
    }
    h2 {
      margin: 0;
      font-size: 1.05rem;
      font-weight: 700;
    }
    .sub {
      margin: 2px 0 0;
      color: var(--muted);
      font-size: 0.84rem;
    }
    .btn {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      gap: 6px;
      border: 1px solid transparent;
      border-radius: 9px;
      padding: 8px 14px;
      font-size: 0.86rem;
      font-weight: 600;
      cursor: pointer;
      text-decoration: none;
      transition: background 0.15s ease;
    }
    .btn-primary {
      background: var(--accent);
      color: #FFFFFF;
    }
    .btn-primary:hover { background: var(--accent-hover); }
    .btn-secondary {
      background: var(--surface-alt);
      color: var(--text);
      border-color: var(--border);
    }
    .btn-secondary:hover { background: #E2E8F0; }
    .dropzone {
      border: 2px dashed #CBD5E1;
      border-radius: 12px;
      background: #F8FAFC;
      padding: 26px 16px;
      text-align: center;
      cursor: pointer;
      transition: border-color 0.15s ease, background 0.15s ease;
    }
    .dropzone.dragover {
      border-color: var(--accent);
      background: var(--accent-soft);
    }
    .dropzone strong { color: var(--accent); }
    .progress-wrap {
      margin-top: 12px;
      display: none;
      flex-direction: column;
      gap: 10px;
      background: #F8FAFC;
      border: 1px solid var(--border);
      border-radius: 12px;
      padding: 12px 14px;
    }
    .progress-head {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 10px;
      flex-wrap: wrap;
    }
    .progress-actions {
      display: inline-flex;
      align-items: center;
      gap: 8px;
      flex-wrap: wrap;
    }
    .progress-track {
      height: 8px;
      width: 100%;
      border-radius: 999px;
      background: #E2E8F0;
      overflow: hidden;
    }
    .progress-fill {
      height: 100%;
      width: 0%;
      background: var(--accent);
      transition: width 0.1s linear;
    }
    .progress-fill.done { background: var(--success); }
    .progress-fill.cancelled { background: #D97706; }
    .progress-fill.failed { background: #DC2626; }
    .transfer-list {
      display: flex;
      flex-direction: column;
      gap: 8px;
      margin-top: 2px;
    }
    .transfer-row {
      background: #FFFFFF;
      border: 1px solid var(--border);
      border-radius: 10px;
      padding: 9px 11px;
      display: flex;
      flex-direction: column;
      gap: 6px;
    }
    .transfer-row-head {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 10px;
      flex-wrap: wrap;
    }
    .transfer-row-title {
      font-size: 0.84rem;
      font-weight: 600;
      color: var(--text);
      word-break: break-word;
      display: flex;
      align-items: center;
      gap: 6px;
      flex-wrap: wrap;
    }
    .transfer-row-size {
      font-size: 0.76rem;
      color: var(--muted);
      font-weight: 500;
    }
    .transfer-row-meta {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 8px;
      flex-wrap: wrap;
      font-size: 0.78rem;
      color: var(--muted);
    }
    .status-pill {
      display: inline-flex;
      align-items: center;
      padding: 2px 8px;
      border-radius: 999px;
      font-size: 0.74rem;
      font-weight: 600;
    }
    .status-pill.active { background: var(--accent-soft); color: var(--accent); }
    .status-pill.done { background: #DCFCE7; color: #15803D; }
    .status-pill.cancelled { background: #FEF3C7; color: #B45309; }
    .status-pill.failed { background: #FEE2E2; color: #B91C1C; }
    .btn-cancel-sm {
      padding: 4px 10px;
      border-radius: 7px;
      border: 1px solid #FECACA;
      background: #FEF2F2;
      color: #DC2626;
      font-size: 0.76rem;
      font-weight: 600;
      cursor: pointer;
    }
    .btn-cancel-sm:hover { background: #FEE2E2; }
    .btn-clear-sm {
      padding: 4px 10px;
      border-radius: 7px;
      border: 1px solid var(--border);
      background: #FFFFFF;
      color: var(--text);
      font-size: 0.76rem;
      font-weight: 600;
      cursor: pointer;
    }
    .btn-clear-sm:hover { background: var(--surface-alt); }
    .text-send-row {
      margin-top: 14px;
      display: flex;
      gap: 8px;
      flex-wrap: wrap;
    }
    .input {
      flex: 1;
      min-width: 220px;
      padding: 9px 12px;
      border-radius: 9px;
      border: 1px solid var(--border);
      background: #FFFFFF;
      color: var(--text);
      font-size: 0.9rem;
      outline: none;
    }
    .input:focus {
      border-color: var(--accent);
      box-shadow: 0 0 0 3px rgba(59, 130, 246, 0.12);
    }
    .text-box {
      margin: 0;
      padding: 12px;
      background: var(--surface-alt);
      border: 1px solid var(--border);
      border-radius: 10px;
      font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
      font-size: 0.86rem;
      white-space: pre-wrap;
      word-break: break-word;
    }
    .toolbar {
      display: flex;
      gap: 10px;
      align-items: center;
      flex-wrap: wrap;
    }
    .grid {
      display: grid;
      grid-template-columns: repeat(auto-fill, minmax(230px, 1fr));
      gap: 12px;
    }
    .file-card {
      border: 1px solid var(--border);
      border-radius: 12px;
      background: var(--surface);
      overflow: hidden;
      display: flex;
      flex-direction: column;
      position: relative;
      transition: border-color 0.15s ease, box-shadow 0.15s ease;
    }
    .file-card.selected {
      border-color: var(--accent);
      box-shadow: 0 0 0 2px rgba(37, 99, 235, 0.22);
    }
    .file-check-label {
      position: absolute;
      top: 8px;
      left: 8px;
      z-index: 4;
      display: inline-flex;
      align-items: center;
      justify-content: center;
      width: 28px;
      height: 28px;
      border-radius: 8px;
      background: rgba(255, 255, 255, 0.92);
      border: 1px solid var(--border);
      cursor: pointer;
      box-shadow: 0 1px 3px rgba(15, 23, 42, 0.12);
    }
    .file-check {
      width: 16px;
      height: 16px;
      margin: 0;
      accent-color: var(--accent);
      cursor: pointer;
    }
    .preview-area {
      height: 124px;
      background: var(--surface-alt);
      display: flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
      overflow: hidden;
    }
    .preview-area img {
      width: 100%;
      height: 100%;
      object-fit: cover;
    }
    .type-badge {
      padding: 6px 12px;
      border-radius: 8px;
      background: var(--accent-soft);
      color: var(--accent);
      font-weight: 700;
      font-size: 0.85rem;
      border: 1px solid #BFDBFE;
    }
    .file-body {
      padding: 12px;
      display: flex;
      flex-direction: column;
      gap: 6px;
      flex: 1;
    }
    .file-name {
      font-weight: 600;
      font-size: 0.9rem;
      word-break: break-word;
    }
    .file-meta {
      font-size: 0.78rem;
      color: var(--muted);
      word-break: break-all;
    }
    .file-actions {
      margin-top: auto;
      padding-top: 8px;
      display: flex;
      gap: 8px;
    }
    .file-actions .btn { flex: 1; padding: 7px 10px; font-size: 0.8rem; }
    .empty {
      padding: 28px;
      text-align: center;
      color: var(--muted);
      font-size: 0.92rem;
    }
    .modal-backdrop {
      position: fixed;
      inset: 0;
      background: rgba(15, 23, 42, 0.55);
      display: none;
      align-items: center;
      justify-content: center;
      padding: 20px;
      z-index: 50;
    }
    .modal {
      background: var(--surface);
      border-radius: 14px;
      max-width: 820px;
      width: 100%;
      max-height: 88vh;
      display: flex;
      flex-direction: column;
      overflow: hidden;
      border: 1px solid var(--border);
    }
    .modal-head {
      padding: 12px 16px;
      border-bottom: 1px solid var(--border);
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 10px;
    }
    .modal-body {
      padding: 16px;
      overflow: auto;
      text-align: center;
      background: #F8FAFC;
    }
    .modal-body img, .modal-body video {
      max-width: 100%;
      max-height: 68vh;
      border-radius: 8px;
    }
    .modal-body iframe {
      width: 100%;
      height: 66vh;
      border: 1px solid var(--border);
      border-radius: 8px;
      background: #FFFFFF;
    }
    .toast {
      position: fixed;
      bottom: 20px;
      right: 20px;
      background: #0F172A;
      color: #FFFFFF;
      padding: 10px 14px;
      border-radius: 10px;
      font-size: 0.86rem;
      display: none;
      z-index: 60;
    }
  </style>
</head>
<body>
  <header class="topbar">
    <div class="topbar-inner">
      <div class="brand">
        $ARCA_BRAND_MARKUP
        <div>
          <div class="brand-name">ARCA Drop</div>
          <div class="brand-sub">Direct Local Wi-Fi File Transfer • Zero Cloud</div>
        </div>
      </div>
      <div class="pill">
        <span class="dot"></span>
        <span id="topbarPillText">${items.size} items (${escapeHtml(FileFormatter.formatFileSize(totalSize))})</span>
      </div>
    </div>
  </header>

  <main class="container">
    $textSection

    <section class="card">
      <div class="section-head">
        <div>
          <h2>Send to Phone</h2>
          <p class="sub">Uploads save directly into: <strong>$escapedFolder</strong></p>
        </div>
      </div>

      <div id="dropzone" class="dropzone" onclick="document.getElementById('fileInput').click()">
        <div>Drop files here or <strong>browse from device</strong></div>
        <div class="sub">Streams directly to storage with zero cloud intermediaries</div>
        <input id="fileInput" type="file" multiple style="display:none" />
      </div>

      <div id="progressWrap" class="progress-wrap">
        <div class="progress-head">
          <span id="progressLabel" style="font-size:0.86rem;font-weight:700;">Uploading…</span>
          <div class="progress-actions">
            <span id="progressSpeed" style="font-size:0.8rem;color:var(--muted);">0%</span>
            <button id="uploadCancelAllBtn" type="button" class="btn-cancel-sm" onclick="cancelAllUploads()">Cancel All</button>
            <button id="uploadClearBtn" type="button" class="btn-clear-sm" style="display:none;" onclick="clearUploadWrap()">Clear</button>
          </div>
        </div>
        <div class="progress-track">
          <div id="progressFill" class="progress-fill"></div>
        </div>
        <div id="uploadFileList" class="transfer-list"></div>
      </div>

      <form class="text-send-row" onsubmit="return sendTextToPhone(event)">
        <input id="textToPhoneInput" class="input" type="text" placeholder="Send a link or text note straight to phone…" />
        <button type="submit" class="btn btn-secondary">Send Text</button>
      </form>
    </section>

    <section class="card">
      <div class="section-head">
        <div>
          <h2 id="sharedSectionTitle">Shared from Phone (${items.size})</h2>
          <p class="sub">Select multiple files to download in parallel, preview inline, or stream as ZIP</p>
        </div>
        <div class="toolbar">
          <input id="searchBox" class="input" style="min-width:180px;" type="search" placeholder="Filter shared items…" oninput="renderFiles()" />
          <span id="downloadAllWrap"></span>
        </div>
      </div>

      <div id="dlProgressWrap" class="progress-wrap" style="margin-bottom:14px;">
        <div class="progress-head">
          <span id="dlProgressLabel" style="font-size:0.86rem;font-weight:700;">Downloading…</span>
          <div class="progress-actions">
            <span id="dlProgressSpeed" style="font-size:0.8rem;color:var(--muted);">0%</span>
            <button id="dlCancelAllBtn" type="button" class="btn-cancel-sm" onclick="cancelAllDownloads()">Cancel All</button>
            <button id="dlClearBtn" type="button" class="btn-clear-sm" style="display:none;" onclick="clearDownloadWrap()">Clear</button>
          </div>
        </div>
        <div class="progress-track">
          <div id="dlProgressFill" class="progress-fill"></div>
        </div>
        <div id="dlFileList" class="transfer-list"></div>
      </div>

      <div id="filesGrid" class="grid"></div>
      <div id="emptyState" class="empty" style="display:none;">No shared files queued yet. Use "Send to Phone" above or add files in ARCA.</div>
    </section>
  </main>

  <div id="previewModal" class="modal-backdrop" onclick="if(event.target===this) closePreview()">
    <div class="modal">
      <div class="modal-head">
        <strong id="previewTitle" style="overflow:hidden;text-overflow:ellipsis;white-space:nowrap;">Preview</strong>
        <button type="button" class="btn btn-secondary" onclick="closePreview()">Close</button>
      </div>
      <div id="previewBody" class="modal-body"></div>
    </div>
  </div>

  <div id="toast" class="toast"></div>

  <script>
    const PIN = "$escapedPin";
    let ITEMS = $itemsJson;
    let currentSharedText = $initialSharedTextJson;
    let isPolling = false;
    const SELECTED_IDS = new Set();

    function esc(s) {
      return String(s).replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;').replace(/'/g,'&#39;');
    }

    function showToast(msg) {
      const el = document.getElementById('toast');
      el.textContent = msg;
      el.style.display = 'block';
      clearTimeout(window.__toastTimer);
      window.__toastTimer = setTimeout(() => { el.style.display = 'none'; }, 2800);
    }

    function extLabel(name, mime) {
      const idx = name.lastIndexOf('.');
      if (idx > 0 && idx < name.length - 1) return name.slice(idx + 1, idx + 6).toUpperCase();
      if (mime.startsWith('audio/')) return 'AUDIO';
      if (mime.startsWith('video/')) return 'VIDEO';
      return 'FILE';
    }

    function canPreviewInline(mime, name) {
      const lower = name.toLowerCase();
      if (lower.endsWith('.html') || lower.endsWith('.htm') || lower.endsWith('.svg')) return false;
      return mime.startsWith('image/') || mime.startsWith('video/') || mime.startsWith('audio/') ||
             mime === 'application/pdf' || mime.startsWith('text/');
    }

    function getFilteredItems() {
      const q = (document.getElementById('searchBox').value || '').trim().toLowerCase();
      return q ? ITEMS.filter(i => i.rel.toLowerCase().includes(q) || i.name.toLowerCase().includes(q)) : ITEMS;
    }

    function pruneSelection() {
      const valid = new Set(ITEMS.map(i => i.id));
      for (const id of Array.from(SELECTED_IDS)) {
        if (!valid.has(id)) SELECTED_IDS.delete(id);
      }
    }

    function toggleSelectItem(id, checked) {
      if (checked) {
        SELECTED_IDS.add(id);
      } else {
        SELECTED_IDS.delete(id);
      }
      renderFiles();
    }

    function toggleSelectAllFiltered() {
      const filtered = getFilteredItems();
      if (!filtered.length) return;
      const allChecked = filtered.every(i => SELECTED_IDS.has(i.id));
      if (allChecked) {
        filtered.forEach(i => SELECTED_IDS.delete(i.id));
      } else {
        filtered.forEach(i => SELECTED_IDS.add(i.id));
      }
      renderFiles();
    }

    function updateSelectionToolbar(filtered) {
      const dlWrap = document.getElementById('downloadAllWrap');
      if (!dlWrap) return;
      if (!ITEMS.length) {
        dlWrap.innerHTML = '';
        return;
      }
      const list = filtered || getFilteredItems();
      const checkedCount = list.filter(i => SELECTED_IDS.has(i.id)).length;
      const allChecked = list.length > 0 && checkedCount === list.length;
      const targetItems = checkedCount > 0 ? list.filter(i => SELECTED_IDS.has(i.id)) : list;
      const targetLabel = checkedCount > 0 ? (checkedCount + ' Selected') : ('All (' + targetItems.length + ')');
      const idsParam = checkedCount > 0 ? ('&ids=' + encodeURIComponent(targetItems.map(i => i.id).join(','))) : '';
      const zipHref = '/download-all?pin=' + encodeURIComponent(PIN) + idsParam;

      dlWrap.innerHTML =
        '<div style="display:flex;gap:8px;flex-wrap:wrap;align-items:center;">' +
          '<button type="button" class="btn btn-secondary" onclick="toggleSelectAllFiltered()">' +
            (allChecked ? 'Clear Selection' : 'Select All') +
          '</button>' +
          '<button type="button" class="btn btn-primary" onclick="downloadSelectedParallel()">' +
            'Download ' + esc(targetLabel) + ' (Parallel)' +
          '</button>' +
          '<a class="btn btn-secondary" href="' + zipHref + '">ZIP ' + esc(targetLabel) + '</a>' +
        '</div>';
    }

    function renderFiles() {
      pruneSelection();
      const grid = document.getElementById('filesGrid');
      const empty = document.getElementById('emptyState');
      const filtered = getFilteredItems();
      updateSelectionToolbar(filtered);

      if (!filtered.length) {
        grid.innerHTML = '';
        empty.style.display = 'block';
        return;
      }
      empty.style.display = 'none';

      grid.innerHTML = filtered.map(item => {
        const isImg = item.mime.startsWith('image/') && !item.name.toLowerCase().endsWith('.svg');
        const isVid = item.mime.startsWith('video/');
        const isChecked = SELECTED_IDS.has(item.id);
        const fileUrl = '/file/' + encodeURIComponent(item.id) + '?pin=' + encodeURIComponent(PIN);
        const thumbUrl = '/thumb/' + encodeURIComponent(item.id) + '?pin=' + encodeURIComponent(PIN);
        const previewHtml = isImg
          ? '<img loading="lazy" src="' + thumbUrl + '" alt="' + esc(item.name) + '" />'
          : (isVid
              ? '<div class="type-badge">VIDEO • ' + esc(extLabel(item.name, item.mime)) + '</div>'
              : '<div class="type-badge">' + esc(extLabel(item.name, item.mime)) + '</div>');
        const previewBtn = canPreviewInline(item.mime, item.name)
          ? '<button type="button" class="btn btn-secondary" onclick="openPreview(\'' + esc(item.id) + '\')">Preview</button>'
          : '';

        return '<article class="file-card' + (isChecked ? ' selected' : '') + '">' +
          '<label class="file-check-label" onclick="event.stopPropagation()">' +
            '<input class="file-check" type="checkbox"' + (isChecked ? ' checked' : '') + ' onchange="toggleSelectItem(\'' + esc(item.id) + '\', this.checked)" />' +
          '</label>' +
          '<div class="preview-area" onclick="openPreview(\'' + esc(item.id) + '\')">' + previewHtml + '</div>' +
          '<div class="file-body">' +
            '<div class="file-name">' + esc(item.name) + '</div>' +
            '<div class="file-meta">' + esc(item.sizeText) + (item.rel !== item.name ? ' • ' + esc(item.rel) : '') + '</div>' +
            '<div class="file-actions">' +
              previewBtn +
              '<a class="btn btn-primary" href="' + fileUrl + '" download="' + esc(item.name) + '" onclick="return downloadFileSmart(event, \'' + esc(item.id) + '\')">Download</a>' +
            '</div>' +
          '</div>' +
        '</article>';
      }).join('');
    }

    function openPreview(id) {
      const item = ITEMS.find(x => x.id === id);
      if (!item) return;
      const url = '/file/' + encodeURIComponent(item.id) + '?inline=1&pin=' + encodeURIComponent(PIN);
      if (!canPreviewInline(item.mime, item.name)) {
        window.location.href = '/file/' + encodeURIComponent(item.id) + '?pin=' + encodeURIComponent(PIN);
        return;
      }

      document.getElementById('previewTitle').textContent = item.rel;
      const body = document.getElementById('previewBody');
      if (item.mime.startsWith('image/')) {
        body.innerHTML = '<img src="' + url + '" alt="' + esc(item.name) + '" />';
      } else if (item.mime.startsWith('video/')) {
        body.innerHTML = '<video controls autoplay src="' + url + '"></video>';
      } else if (item.mime.startsWith('audio/')) {
        body.innerHTML = '<audio controls autoplay style="width:100%" src="' + url + '"></audio>';
      } else {
        body.innerHTML = '<iframe src="' + url + '"></iframe>';
      }
      document.getElementById('previewModal').style.display = 'flex';
    }

    function closePreview() {
      document.getElementById('previewBody').innerHTML = '';
      document.getElementById('previewModal').style.display = 'none';
    }

    function copySharedText() {
      const text = document.getElementById('sharedTextBox')?.textContent || '';
      navigator.clipboard?.writeText(text).then(() => showToast('Copied text to clipboard')).catch(() => showToast('Copy failed'));
    }

    async function sendTextToPhone(e) {
      e.preventDefault();
      const input = document.getElementById('textToPhoneInput');
      const val = input.value.trim();
      if (!val) return false;
      try {
        const res = await fetch('/api/text?pin=' + encodeURIComponent(PIN), {
          method: 'POST',
          headers: { 'Content-Type': 'text/plain; charset=utf-8', 'X-Arca-Drop-Pin': PIN },
          body: val
        });
        if (res.ok) {
          input.value = '';
          showToast('Text sent to phone');
        } else {
          showToast('Failed to send text');
        }
      } catch (_) {
        showToast('Connection failed');
      }
      return false;
    }

    const dropzone = document.getElementById('dropzone');
    const fileInput = document.getElementById('fileInput');
    dropzone.addEventListener('dragover', e => { e.preventDefault(); dropzone.classList.add('dragover'); });
    dropzone.addEventListener('dragleave', () => dropzone.classList.remove('dragover'));
    dropzone.addEventListener('drop', e => {
      e.preventDefault();
      dropzone.classList.remove('dragover');
      if (e.dataTransfer?.files?.length) uploadFiles(Array.from(e.dataTransfer.files));
    });
    fileInput.addEventListener('change', () => {
      if (fileInput.files?.length) uploadFiles(Array.from(fileInput.files));
      fileInput.value = '';
    });

    const CHUNK_THRESHOLD_BYTES = 8 * 1024 * 1024;
    const CHUNK_SIZE_BYTES = 4 * 1024 * 1024;
    const PARALLEL_WORKERS = 6;
    const MAX_CONCURRENT_LARGE_UPLOADS = 3;
    const MAX_CONCURRENT_BLOB_DOWNLOADS = 3;

    function createSemaphore(limit) {
      let active = 0;
      const waiters = [];
      return {
        async acquire() {
          if (active < limit) {
            active++;
            return;
          }
          await new Promise(resolve => waiters.push(resolve));
        },
        release() {
          if (waiters.length > 0) {
            waiters.shift()();
          } else {
            active = Math.max(0, active - 1);
          }
        }
      };
    }

    function formatBytes(bytes) {
      const b = Math.max(0, Number(bytes) || 0);
      if (b < 1024) return b.toFixed(0) + ' B';
      if (b < 1024 * 1024) return (b / 1024).toFixed(1) + ' KB';
      if (b < 1024 * 1024 * 1024) return (b / (1024 * 1024)).toFixed(1) + ' MB';
      return (b / (1024 * 1024 * 1024)).toFixed(2) + ' GB';
    }

    function formatSpeed(bps) {
      if (!bps || bps <= 0) return '0 B/s';
      return formatBytes(bps) + '/s';
    }

    function formatDurationMs(ms) {
      const totalMs = Math.max(0, Math.round(ms));
      const secs = Math.floor(totalMs / 1000);
      const remMs = totalMs % 1000;
      const msStr = String(remMs).padStart(3, '0');
      if (secs < 60) return secs + 's ' + msStr + 'ms';
      const mins = Math.floor(secs / 60);
      return mins + 'm ' + (secs % 60) + 's ' + msStr + 'ms';
    }

    function formatElapsedLive(ms) {
      const clamped = Math.max(0, ms);
      if (clamped < 60000) return (clamped / 1000).toFixed(1) + 's';
      const totalSec = Math.floor(clamped / 1000);
      return Math.floor(totalSec / 60) + 'm ' + (totalSec % 60) + 's';
    }

    function formatEtaSec(remBytes, bps) {
      if (!bps || bps <= 0 || remBytes <= 0) return '';
      const sec = Math.max(1, Math.ceil(remBytes / bps));
      if (sec < 60) return '~' + sec + 's left';
      return '~' + Math.floor(sec / 60) + 'm ' + (sec % 60) + 's left';
    }

    let nextTransferUid = 1;
    function makeUid(prefix) {
      return prefix + '-' + (nextTransferUid++);
    }

    function reportTransferEvent(name, direction, status, loaded, total, durationMs, uploadId) {
      try {
        fetch('/api/transfer/event?pin=' + encodeURIComponent(PIN), {
          method: 'POST',
          headers: { 'Content-Type': 'application/json; charset=utf-8', 'X-Arca-Drop-Pin': PIN },
          body: JSON.stringify({
            name: String(name || 'file'),
            direction: String(direction || 'SENT'),
            status: String(status || 'COMPLETED'),
            loaded: Math.max(0, Math.round(loaded || 0)),
            total: Math.max(0, Math.round(total || 0)),
            durationMs: Math.max(0, Math.round(durationMs || 0)),
            uploadId: uploadId || null
          })
        }).catch(() => {});
      } catch (_) {}
    }

    function ensureTransferRow(listEl, prefix, task, onCancel) {
      const rowId = prefix + '-row-' + task.uid;
      let row = document.getElementById(rowId);
      if (row) return;
      row = document.createElement('div');
      row.id = rowId;
      row.className = 'transfer-row';
      row.innerHTML =
        '<div class="transfer-row-head">' +
          '<div class="transfer-row-title">' +
            '<span class="transfer-row-name">' + esc(task.name) + '</span>' +
            '<span class="transfer-row-size">(' + esc(formatBytes(task.total)) + ')</span>' +
            '<span class="status-pill active" id="' + prefix + '-pill-' + task.uid + '">Queued</span>' +
          '</div>' +
          '<button type="button" class="btn-cancel-sm" id="' + prefix + '-cancel-' + task.uid + '">Cancel</button>' +
        '</div>' +
        '<div class="progress-track">' +
          '<div class="progress-fill" id="' + prefix + '-fill-' + task.uid + '"></div>' +
        '</div>' +
        '<div class="transfer-row-meta">' +
          '<span id="' + prefix + '-left-' + task.uid + '"></span>' +
          '<span id="' + prefix + '-right-' + task.uid + '"></span>' +
        '</div>';
      const btn = row.querySelector('#' + prefix + '-cancel-' + task.uid);
      if (btn) {
        btn.onclick = () => onCancel(task.uid);
      }
      listEl.appendChild(row);
    }

    function updateTransferRow(prefix, task, doneWord, now) {
      const pill = document.getElementById(prefix + '-pill-' + task.uid);
      const fill = document.getElementById(prefix + '-fill-' + task.uid);
      const left = document.getElementById(prefix + '-left-' + task.uid);
      const right = document.getElementById(prefix + '-right-' + task.uid);
      const cancelBtn = document.getElementById(prefix + '-cancel-' + task.uid);
      if (!pill || !fill || !left || !right) return;

      const total = Math.max(task.total || 0, 1);
      const loaded = Math.min(total, Math.max(task.loaded || 0, 0));
      const pct = task.status === 'done' ? 100 : Math.min(100, Math.round((loaded * 100) / total));
      const startRef = task.startedAt || now;
      const endRef = task.endedAt || now;
      const elapsedMs = Math.max(0, endRef - startRef);
      const elapsedSec = Math.max(elapsedMs / 1000, 0.05);
      const avgBps = (task.status === 'done' ? (task.total || loaded) : loaded) / elapsedSec;

      if (task.status === 'done') {
        pill.className = 'status-pill done';
        pill.textContent = doneWord + ' in ' + formatDurationMs(elapsedMs);
        fill.className = 'progress-fill done';
        fill.style.width = '100%';
        if (cancelBtn) cancelBtn.style.display = 'none';
        left.textContent = formatBytes(task.total) + ' • Avg ' + formatSpeed(avgBps);
        right.textContent = '100% • ' + formatDurationMs(elapsedMs);
      } else if (task.status === 'cancelled') {
        pill.className = 'status-pill cancelled';
        pill.textContent = 'Cancelled';
        fill.className = 'progress-fill cancelled';
        fill.style.width = pct + '%';
        if (cancelBtn) cancelBtn.style.display = 'none';
        left.textContent = formatBytes(loaded) + ' / ' + formatBytes(task.total);
        right.textContent = pct + '% • Stopped at ' + formatDurationMs(elapsedMs);
      } else if (task.status === 'failed') {
        pill.className = 'status-pill failed';
        pill.textContent = 'Failed';
        fill.className = 'progress-fill failed';
        fill.style.width = pct + '%';
        if (cancelBtn) cancelBtn.style.display = 'none';
        left.textContent = formatBytes(loaded) + ' / ' + formatBytes(task.total);
        right.textContent = (task.errorText || 'Transfer error') + ' • ' + formatDurationMs(elapsedMs);
      } else if (task.status === 'queued') {
        pill.className = 'status-pill active';
        pill.textContent = 'Queued';
        fill.className = 'progress-fill';
        fill.style.width = '0%';
        if (cancelBtn) cancelBtn.style.display = 'inline-block';
        left.textContent = '0 B / ' + formatBytes(task.total);
        right.textContent = 'Waiting for slot…';
      } else {
        pill.className = 'status-pill active';
        pill.textContent = pct + '%';
        fill.className = 'progress-fill';
        fill.style.width = pct + '%';
        if (cancelBtn) cancelBtn.style.display = 'inline-block';
        const remBytes = Math.max(0, total - loaded);
        const eta = formatEtaSec(remBytes, avgBps);
        left.textContent = formatBytes(loaded) + ' / ' + formatBytes(task.total);
        right.textContent = formatSpeed(avgBps) + ' • ' + formatElapsedLive(elapsedMs) + (eta ? (' • ' + eta) : '');
      }
    }

    let saveQueuePromise = Promise.resolve();
    function enqueueBrowserSave(blobOrUrl, fileName, isObjectUrl) {
      saveQueuePromise = saveQueuePromise.then(() => new Promise(resolve => {
        const href = isObjectUrl ? blobOrUrl : URL.createObjectURL(blobOrUrl);
        const a = document.createElement('a');
        a.href = href;
        a.download = fileName;
        document.body.appendChild(a);
        a.click();
        a.remove();
        setTimeout(() => URL.revokeObjectURL(href), 10000);
        setTimeout(resolve, 180);
      }));
      return saveQueuePromise;
    }

    function triggerDirectDownloadIframe(url, task) {
      const iframe = document.createElement('iframe');
      iframe.style.display = 'none';
      iframe.src = url;
      document.body.appendChild(iframe);
      if (task && Array.isArray(task.iframes)) {
        task.iframes.push(iframe);
      }
      setTimeout(() => {
        try { iframe.remove(); } catch (_) {}
      }, 60000);
    }

    async function ensureNestedFileWritable(rootDirHandle, relativePath, fallbackName) {
      const cleanParts = String(relativePath || fallbackName)
        .replace(/\\/g, '/')
        .split('/')
        .map(s => s.trim())
        .filter(s => s && s !== '.' && s !== '..');
      if (!cleanParts.length) cleanParts.push(fallbackName || 'file');
      let dir = rootDirHandle;
      for (let i = 0; i < cleanParts.length - 1; i++) {
        dir = await dir.getDirectoryHandle(cleanParts[i], { create: true });
      }
      const fh = await dir.getFileHandle(cleanParts[cleanParts.length - 1], { create: true });
      return await fh.createWritable();
    }

    async function fetchItemToWritableOrBlob(item, writable, onDeltaBytes, streamSem, task) {
      const url = '/file/' + encodeURIComponent(item.id) + '?pin=' + encodeURIComponent(PIN);
      const total = Math.max(item.size || 0, 0);
      const signal = task.abortController.signal;

      if (task.cancelled) throw new DOMException('Cancelled', 'AbortError');

      if (total <= CHUNK_THRESHOLD_BYTES) {
        await streamSem.acquire();
        try {
          if (task.cancelled) throw new DOMException('Cancelled', 'AbortError');
          const res = await fetch(url, { headers: { 'X-Arca-Drop-Pin': PIN }, signal });
          if (!res.ok) throw new Error('HTTP ' + res.status);
          const buf = await res.arrayBuffer();
          if (task.cancelled) throw new DOMException('Cancelled', 'AbortError');
          onDeltaBytes(buf.byteLength);
          if (writable) {
            await writable.write({ type: 'write', position: 0, data: buf });
            await writable.close();
            task.writable = null;
            return null;
          }
          return new Blob([buf], { type: item.mime || 'application/octet-stream' });
        } catch (err) {
          if (writable) {
            try { await writable.abort(); } catch (__) {}
            task.writable = null;
          }
          throw err;
        } finally {
          streamSem.release();
        }
      }

      const chunks = [];
      for (let off = 0; off < total; off += CHUNK_SIZE_BYTES) {
        chunks.push({ index: chunks.length, start: off, end: Math.min(total - 1, off + CHUNK_SIZE_BYTES - 1) });
      }
      const memoryParts = writable ? null : new Array(chunks.length);
      let cursor = 0;

      async function chunkWorker() {
        while (true) {
          if (task.cancelled) break;
          const idx = cursor++;
          if (idx >= chunks.length) break;
          const part = chunks[idx];
          await streamSem.acquire();
          try {
            if (task.cancelled) break;
            const res = await fetch(url, {
              headers: {
                'Range': 'bytes=' + part.start + '-' + part.end,
                'X-Arca-Drop-Pin': PIN
              },
              signal
            });
            if (!res.ok) throw new Error('HTTP ' + res.status);
            const buf = await res.arrayBuffer();
            if (task.cancelled) throw new DOMException('Cancelled', 'AbortError');
            if (writable) {
              await writable.write({ type: 'write', position: part.start, data: buf });
            } else {
              memoryParts[part.index] = buf;
            }
            onDeltaBytes(buf.byteLength);
          } finally {
            streamSem.release();
          }
        }
      }

      const workerCount = Math.min(PARALLEL_WORKERS, chunks.length);
      try {
        await Promise.all(Array.from({ length: workerCount }, () => chunkWorker()));
        if (task.cancelled) throw new DOMException('Cancelled', 'AbortError');
        if (writable) {
          await writable.close();
          task.writable = null;
          return null;
        }
        return new Blob(memoryParts, { type: item.mime || 'application/octet-stream' });
      } catch (err) {
        if (writable) {
          try { await writable.abort(); } catch (__) {}
          task.writable = null;
        }
        throw err;
      }
    }

    const DOWNLOAD_TASKS = [];
    let downloadBatchStartedAt = 0;
    let downloadBatchEndedAt = 0;
    let downloadTicker = null;
    const downloadStreamSem = createSemaphore(PARALLEL_WORKERS);

    function startDownloadTicker() {
      if (downloadTicker) return;
      downloadTicker = setInterval(() => {
        const hasActive = DOWNLOAD_TASKS.some(t => t.status === 'queued' || t.status === 'active');
        refreshDownloadUi();
        if (!hasActive) {
          clearInterval(downloadTicker);
          downloadTicker = null;
        }
      }, 250);
    }

    function clearDownloadWrap() {
      if (DOWNLOAD_TASKS.some(t => t.status === 'queued' || t.status === 'active')) return;
      DOWNLOAD_TASKS.length = 0;
      downloadBatchStartedAt = 0;
      downloadBatchEndedAt = 0;
      const wrap = document.getElementById('dlProgressWrap');
      const list = document.getElementById('dlFileList');
      const fill = document.getElementById('dlProgressFill');
      if (list) list.innerHTML = '';
      if (fill) {
        fill.style.width = '0%';
        fill.className = 'progress-fill';
      }
      if (wrap) wrap.style.display = 'none';
    }

    async function cancelDownloadTask(uid) {
      const task = DOWNLOAD_TASKS.find(t => t.uid === uid);
      if (!task || (task.status !== 'queued' && task.status !== 'active')) return;
      task.cancelled = true;
      task.status = 'cancelled';
      task.endedAt = performance.now();
      const durMs = task.startedAt ? Math.max(0, task.endedAt - task.startedAt) : 0;
      reportTransferEvent(task.name, 'SENT', 'CANCELLED', task.loaded, task.total, durMs, task.uid);
      try { task.abortController.abort(); } catch (_) {}
      if (task.writable) {
        try { await task.writable.abort(); } catch (_) {}
        task.writable = null;
      }
      if (Array.isArray(task.iframes)) {
        for (const frame of task.iframes) {
          try {
            frame.src = 'about:blank';
            frame.remove();
          } catch (_) {}
        }
        task.iframes.length = 0;
      }
      refreshDownloadUi();
    }

    async function cancelAllDownloads() {
      const targets = DOWNLOAD_TASKS.filter(t => t.status === 'queued' || t.status === 'active');
      await Promise.all(targets.map(t => cancelDownloadTask(t.uid)));
      showToast('Cancelled downloads');
    }

    function refreshDownloadUi() {
      const wrap = document.getElementById('dlProgressWrap');
      const fill = document.getElementById('dlProgressFill');
      const label = document.getElementById('dlProgressLabel');
      const speed = document.getElementById('dlProgressSpeed');
      const listEl = document.getElementById('dlFileList');
      const cancelAllBtn = document.getElementById('dlCancelAllBtn');
      const clearBtn = document.getElementById('dlClearBtn');
      if (!wrap || !fill || !label || !speed || !listEl) return;
      if (!DOWNLOAD_TASKS.length) {
        wrap.style.display = 'none';
        return;
      }

      wrap.style.display = 'flex';
      const now = performance.now();
      let totalBytes = 0;
      let loadedBytes = 0;
      let doneCount = 0;
      let cancelledCount = 0;
      let failedCount = 0;
      let activeCount = 0;

      for (const task of DOWNLOAD_TASKS) {
        ensureTransferRow(listEl, 'dl', task, cancelDownloadTask);
        updateTransferRow('dl', task, 'Saved', now);
        totalBytes += Math.max(task.total || 0, 1);
        loadedBytes += Math.min(Math.max(task.total || 0, 1), Math.max(task.loaded || 0, 0));
        if (task.status === 'done') doneCount++;
        else if (task.status === 'cancelled') cancelledCount++;
        else if (task.status === 'failed') failedCount++;
        else activeCount++;
      }

      const settledCount = doneCount + cancelledCount + failedCount;
      const pct = totalBytes > 0 ? Math.min(100, Math.round((loadedBytes * 100) / totalBytes)) : 0;

      if (activeCount > 0) {
        downloadBatchEndedAt = 0;
        const batchElapsedMs = Math.max(1, now - (downloadBatchStartedAt || now));
        const bps = loadedBytes / Math.max(batchElapsedMs / 1000, 0.05);
        const eta = formatEtaSec(Math.max(0, totalBytes - loadedBytes), bps);
        fill.className = 'progress-fill';
        fill.style.width = pct + '%';
        label.textContent = DOWNLOAD_TASKS.length === 1
          ? ('Downloading (' + PARALLEL_WORKERS + ' streams): ' + DOWNLOAD_TASKS[0].name)
          : ('Downloading ' + DOWNLOAD_TASKS.length + ' files (' + settledCount + '/' + DOWNLOAD_TASKS.length + ' • ' + PARALLEL_WORKERS + ' streams)');
        speed.textContent = pct + '% • ' + formatSpeed(bps) + ' • ' + formatElapsedLive(batchElapsedMs) + (eta ? (' • ' + eta) : '');
        if (cancelAllBtn) cancelAllBtn.style.display = 'inline-block';
        if (clearBtn) clearBtn.style.display = 'none';
      } else {
        if (!downloadBatchEndedAt) downloadBatchEndedAt = now;
        const batchElapsedMs = Math.max(1, downloadBatchEndedAt - (downloadBatchStartedAt || now));
        const avgBps = loadedBytes / Math.max(batchElapsedMs / 1000, 0.001);
        fill.style.width = (doneCount === DOWNLOAD_TASKS.length ? 100 : pct) + '%';
        if (cancelAllBtn) cancelAllBtn.style.display = 'none';
        if (clearBtn) clearBtn.style.display = 'inline-block';
        if (cancelledCount > 0 && doneCount === 0 && failedCount === 0) {
          fill.className = 'progress-fill cancelled';
          label.textContent = 'Cancelled ' + cancelledCount + (cancelledCount === 1 ? ' download' : ' downloads');
          speed.textContent = 'Stopped at ' + formatDurationMs(batchElapsedMs);
        } else if (failedCount > 0 || cancelledCount > 0) {
          fill.className = doneCount > 0 ? 'progress-fill done' : 'progress-fill failed';
          label.textContent = 'Saved ' + doneCount + ' of ' + DOWNLOAD_TASKS.length + ' in ' + formatDurationMs(batchElapsedMs);
          speed.textContent = 'Avg ' + formatSpeed(avgBps);
        } else {
          fill.className = 'progress-fill done';
          label.textContent = 'Saved ' + doneCount + (doneCount === 1 ? ' file' : ' files') + ' in ' + formatDurationMs(batchElapsedMs);
          speed.textContent = '100% • Avg ' + formatSpeed(avgBps);
        }
      }
    }

    async function downloadFileSmart(e, id) {
      const item = ITEMS.find(x => x.id === id);
      if (!item || item.size <= CHUNK_THRESHOLD_BYTES) return true;

      const hasSavePicker = typeof window.showSaveFilePicker === 'function';
      const isMobile = /Android|iPhone|iPad|iPod/i.test(navigator.userAgent || '');
      const maxRamBlobBytes = isMobile ? (64 * 1024 * 1024) : (256 * 1024 * 1024);

      if (!hasSavePicker && item.size > maxRamBlobBytes) {
        return true;
      }

      e.preventDefault();
      let writable = null;
      try {
        if (hasSavePicker) {
          const handle = await window.showSaveFilePicker({ suggestedName: item.name });
          writable = await handle.createWritable();
        }
      } catch (err) {
        if (err && err.name === 'AbortError') return false;
        writable = null;
        if (item.size > maxRamBlobBytes) {
          window.location.href = '/file/' + encodeURIComponent(item.id) + '?pin=' + encodeURIComponent(PIN);
          return false;
        }
      }

      const hasActive = DOWNLOAD_TASKS.some(t => t.status === 'queued' || t.status === 'active');
      if (!hasActive) {
        clearDownloadWrap();
        downloadBatchStartedAt = performance.now();
      }
      const task = {
        uid: makeUid('dl'),
        item,
        name: item.name,
        total: Math.max(item.size || 0, 1),
        loaded: 0,
        status: 'active',
        startedAt: performance.now(),
        endedAt: 0,
        abortController: new AbortController(),
        writable,
        iframes: [],
        cancelled: false,
        errorText: ''
      };
      DOWNLOAD_TASKS.push(task);
      refreshDownloadUi();
      startDownloadTicker();

      try {
        const blob = await fetchItemToWritableOrBlob(item, writable, (delta) => {
          if (task.cancelled) return;
          task.loaded += delta;
          refreshDownloadUi();
        }, downloadStreamSem, task);
        if (task.cancelled) return false;
        if (blob) {
          await enqueueBrowserSave(blob, item.name, false);
        }
        task.loaded = task.total;
        task.status = 'done';
        task.endedAt = performance.now();
        reportTransferEvent(item.name, 'SENT', 'COMPLETED', task.total, task.total, task.endedAt - task.startedAt, task.uid);
        refreshDownloadUi();
        showToast('Saved ' + item.name + ' in ' + formatDurationMs(task.endedAt - task.startedAt));
      } catch (err) {
        if (task.cancelled || (err && err.name === 'AbortError')) {
          task.status = 'cancelled';
          task.endedAt = task.endedAt || performance.now();
          refreshDownloadUi();
        } else {
          task.status = 'failed';
          task.endedAt = performance.now();
          task.errorText = (err && err.message) ? err.message : 'Failed';
          reportTransferEvent(item.name, 'SENT', 'FAILED', task.loaded, task.total, task.endedAt - task.startedAt, task.uid);
          refreshDownloadUi();
          showToast('Parallel download failed — using direct stream');
          window.location.href = '/file/' + encodeURIComponent(item.id) + '?pin=' + encodeURIComponent(PIN);
        }
      }
      return false;
    }

    async function downloadSelectedParallel() {
      const filtered = getFilteredItems();
      const selected = filtered.filter(i => SELECTED_IDS.has(i.id));
      const targets = selected.length > 0 ? selected : filtered;
      if (!targets.length) {
        showToast('No files selected');
        return;
      }

      if (targets.length === 1 && targets[0].size > CHUNK_THRESHOLD_BYTES) {
        await downloadFileSmart({ preventDefault: () => {} }, targets[0].id);
        return;
      }

      let dirHandle = null;
      if (typeof window.showDirectoryPicker === 'function') {
        try {
          dirHandle = await window.showDirectoryPicker({ mode: 'readwrite' });
        } catch (err) {
          if (err && err.name === 'AbortError') return;
          dirHandle = null;
        }
      }

      const isMobile = /Android|iPhone|iPad|iPod/i.test(navigator.userAgent || '');
      const maxRamBlobBytes = isMobile ? (64 * 1024 * 1024) : (256 * 1024 * 1024);
      const streamablePairs = [];
      const oversizedPairs = [];

      const hasActive = DOWNLOAD_TASKS.some(t => t.status === 'queued' || t.status === 'active');
      if (!hasActive) {
        clearDownloadWrap();
        downloadBatchStartedAt = performance.now();
      }

      for (const item of targets) {
        const task = {
          uid: makeUid('dl'),
          item,
          name: item.name,
          total: Math.max(item.size || 0, 1),
          loaded: 0,
          status: 'queued',
          startedAt: 0,
          endedAt: 0,
          abortController: new AbortController(),
          writable: null,
          iframes: [],
          cancelled: false,
          errorText: ''
        };
        DOWNLOAD_TASKS.push(task);
        if (dirHandle || item.size <= maxRamBlobBytes) {
          streamablePairs.push({ item, task });
        } else {
          oversizedPairs.push({ item, task });
        }
      }

      refreshDownloadUi();
      startDownloadTicker();

      let fileCursor = 0;
      const fileWorkerLimit = dirHandle
        ? Math.min(PARALLEL_WORKERS, streamablePairs.length)
        : Math.min(MAX_CONCURRENT_BLOB_DOWNLOADS, streamablePairs.length);

      async function fileWorker() {
        while (true) {
          const idx = fileCursor++;
          if (idx >= streamablePairs.length) break;
          const pair = streamablePairs[idx];
          const item = pair.item;
          const task = pair.task;
          if (task.cancelled) continue;
          task.status = 'active';
          task.startedAt = performance.now();
          refreshDownloadUi();
          try {
            const writable = dirHandle
              ? await ensureNestedFileWritable(dirHandle, item.rel, item.name)
              : null;
            task.writable = writable;
            if (task.cancelled) {
              if (writable) {
                try { await writable.abort(); } catch (_) {}
                task.writable = null;
              }
              continue;
            }
            const blob = await fetchItemToWritableOrBlob(item, writable, (delta) => {
              if (task.cancelled) return;
              task.loaded += delta;
              refreshDownloadUi();
            }, downloadStreamSem, task);
            if (task.cancelled) continue;
            if (blob) {
              await enqueueBrowserSave(blob, item.name, false);
            }
            task.loaded = task.total;
            task.status = 'done';
            task.endedAt = performance.now();
            reportTransferEvent(item.name, 'SENT', 'COMPLETED', task.total, task.total, task.endedAt - task.startedAt, task.uid);
          } catch (err) {
            if (task.cancelled || (err && err.name === 'AbortError')) {
              task.status = 'cancelled';
              task.endedAt = task.endedAt || performance.now();
            } else {
              task.status = 'failed';
              task.endedAt = performance.now();
              task.errorText = (err && err.message) ? err.message : 'Failed';
              reportTransferEvent(item.name, 'SENT', 'FAILED', task.loaded, task.total, task.endedAt - task.startedAt, task.uid);
            }
          } finally {
            refreshDownloadUi();
          }
        }
      }

      await Promise.all(Array.from({ length: fileWorkerLimit }, () => fileWorker()));
      for (const pair of oversizedPairs) {
        if (pair.task.cancelled) continue;
        pair.task.status = 'active';
        pair.task.startedAt = performance.now();
        refreshDownloadUi();
        const url = '/file/' + encodeURIComponent(pair.item.id) + '?pin=' + encodeURIComponent(PIN);
        triggerDirectDownloadIframe(url, pair.task);
        pair.task.loaded = pair.task.total;
        pair.task.status = 'done';
        pair.task.endedAt = performance.now();
        refreshDownloadUi();
        await new Promise(r => setTimeout(r, 350));
      }
      await saveQueuePromise;
      refreshDownloadUi();

      const okFiles = DOWNLOAD_TASKS.filter(t => t.status === 'done').length;
      if (okFiles > 0) {
        showToast('Saved ' + okFiles + ' of ' + DOWNLOAD_TASKS.length + ' file(s) in parallel');
      }
    }

    const UPLOAD_TASKS = [];
    let uploadBatchStartedAt = 0;
    let uploadBatchEndedAt = 0;
    let uploadTicker = null;
    const uploadStreamSem = createSemaphore(PARALLEL_WORKERS);

    function startUploadTicker() {
      if (uploadTicker) return;
      uploadTicker = setInterval(() => {
        const hasActive = UPLOAD_TASKS.some(t => t.status === 'queued' || t.status === 'active');
        refreshUploadUi();
        if (!hasActive) {
          clearInterval(uploadTicker);
          uploadTicker = null;
        }
      }, 250);
    }

    function clearUploadWrap() {
      if (UPLOAD_TASKS.some(t => t.status === 'queued' || t.status === 'active')) return;
      UPLOAD_TASKS.length = 0;
      uploadBatchStartedAt = 0;
      uploadBatchEndedAt = 0;
      const wrap = document.getElementById('progressWrap');
      const list = document.getElementById('uploadFileList');
      const fill = document.getElementById('progressFill');
      if (list) list.innerHTML = '';
      if (fill) {
        fill.style.width = '0%';
        fill.className = 'progress-fill';
      }
      if (wrap) wrap.style.display = 'none';
    }

    function abortUploadTaskHandles(task) {
      if (task.abortController) {
        try { task.abortController.abort(); } catch (_) {}
      }
      if (task.xhrs) {
        for (const xhr of Array.from(task.xhrs)) {
          try { xhr.abort(); } catch (_) {}
        }
        task.xhrs.clear();
      }
    }

    function cancelUploadTask(uid) {
      const task = UPLOAD_TASKS.find(t => t.uid === uid);
      if (!task || (task.status !== 'queued' && task.status !== 'active')) return;
      task.cancelled = true;
      task.status = 'cancelled';
      task.endedAt = performance.now();
      const durMs = task.startedAt ? Math.max(0, task.endedAt - task.startedAt) : 0;
      const abortId = task.uploadId;
      if (abortId) {
        const abortUrl = '/api/upload/abort?id=' + encodeURIComponent(abortId) +
          '&name=' + encodeURIComponent(task.name) +
          '&loaded=' + Math.round(task.loaded || 0) +
          '&total=' + Math.round(task.total || 0) +
          '&durationMs=' + Math.round(durMs) +
          '&pin=' + encodeURIComponent(PIN);
        if (task.isLegacy) {
          let didAbortHandles = false;
          const finishHandles = () => {
            if (didAbortHandles) return;
            didAbortHandles = true;
            abortUploadTaskHandles(task);
          };
          setTimeout(finishHandles, 90);
          fetch(abortUrl, {
            method: 'POST',
            headers: { 'X-Arca-Drop-Pin': PIN }
          }).catch(() => {}).finally(finishHandles);
        } else {
          abortUploadTaskHandles(task);
          fetch(abortUrl, {
            method: 'POST',
            headers: { 'X-Arca-Drop-Pin': PIN }
          }).catch(() => {});
        }
      } else {
        abortUploadTaskHandles(task);
        reportTransferEvent(task.name, 'RECEIVED', 'CANCELLED', task.loaded, task.total, durMs, task.uid);
      }
      refreshUploadUi();
    }

    function cancelAllUploads() {
      let count = 0;
      for (const task of UPLOAD_TASKS) {
        if (task.status === 'queued' || task.status === 'active') {
          cancelUploadTask(task.uid);
          count++;
        }
      }
      if (count > 0) {
        showToast('Cancelled ' + count + (count === 1 ? ' transfer' : ' transfers'));
      }
    }

    function refreshUploadUi() {
      const wrap = document.getElementById('progressWrap');
      const fill = document.getElementById('progressFill');
      const label = document.getElementById('progressLabel');
      const speed = document.getElementById('progressSpeed');
      const listEl = document.getElementById('uploadFileList');
      const cancelAllBtn = document.getElementById('uploadCancelAllBtn');
      const clearBtn = document.getElementById('uploadClearBtn');
      if (!wrap || !fill || !label || !speed || !listEl) return;
      if (!UPLOAD_TASKS.length) {
        wrap.style.display = 'none';
        return;
      }

      wrap.style.display = 'flex';
      const now = performance.now();
      let totalBytes = 0;
      let loadedBytes = 0;
      let doneCount = 0;
      let cancelledCount = 0;
      let failedCount = 0;
      let activeCount = 0;

      for (const task of UPLOAD_TASKS) {
        ensureTransferRow(listEl, 'up', task, cancelUploadTask);
        updateTransferRow('up', task, 'Sent', now);
        totalBytes += Math.max(task.total || 0, 1);
        loadedBytes += Math.min(Math.max(task.total || 0, 1), Math.max(task.loaded || 0, 0));
        if (task.status === 'done') doneCount++;
        else if (task.status === 'cancelled') cancelledCount++;
        else if (task.status === 'failed') failedCount++;
        else activeCount++;
      }

      const settledCount = doneCount + cancelledCount + failedCount;
      const pct = totalBytes > 0 ? Math.min(100, Math.round((loadedBytes * 100) / totalBytes)) : 0;

      if (activeCount > 0) {
        uploadBatchEndedAt = 0;
        const batchElapsedMs = Math.max(1, now - (uploadBatchStartedAt || now));
        const bps = loadedBytes / Math.max(batchElapsedMs / 1000, 0.05);
        const eta = formatEtaSec(Math.max(0, totalBytes - loadedBytes), bps);
        fill.className = 'progress-fill';
        fill.style.width = pct + '%';
        label.textContent = UPLOAD_TASKS.length === 1
          ? ('Sending (' + PARALLEL_WORKERS + ' streams): ' + UPLOAD_TASKS[0].name)
          : ('Sharing ' + UPLOAD_TASKS.length + ' files (' + settledCount + '/' + UPLOAD_TASKS.length + ' • ' + PARALLEL_WORKERS + ' streams)');
        speed.textContent = pct + '% • ' + formatSpeed(bps) + ' • ' + formatElapsedLive(batchElapsedMs) + (eta ? (' • ' + eta) : '');
        if (cancelAllBtn) cancelAllBtn.style.display = 'inline-block';
        if (clearBtn) clearBtn.style.display = 'none';
      } else {
        if (!uploadBatchEndedAt) uploadBatchEndedAt = now;
        const batchElapsedMs = Math.max(1, uploadBatchEndedAt - (uploadBatchStartedAt || now));
        const avgBps = loadedBytes / Math.max(batchElapsedMs / 1000, 0.001);
        fill.style.width = (doneCount === UPLOAD_TASKS.length ? 100 : pct) + '%';
        if (cancelAllBtn) cancelAllBtn.style.display = 'none';
        if (clearBtn) clearBtn.style.display = 'inline-block';
        if (cancelledCount > 0 && doneCount === 0 && failedCount === 0) {
          fill.className = 'progress-fill cancelled';
          label.textContent = 'Cancelled ' + cancelledCount + (cancelledCount === 1 ? ' transfer' : ' transfers');
          speed.textContent = 'Stopped at ' + formatDurationMs(batchElapsedMs);
        } else if (failedCount > 0 || cancelledCount > 0) {
          fill.className = doneCount > 0 ? 'progress-fill done' : 'progress-fill failed';
          label.textContent = 'Sent ' + doneCount + ' of ' + UPLOAD_TASKS.length + ' in ' + formatDurationMs(batchElapsedMs);
          speed.textContent = 'Avg ' + formatSpeed(avgBps);
        } else {
          fill.className = 'progress-fill done';
          label.textContent = 'Sent ' + doneCount + (doneCount === 1 ? ' file' : ' files') + ' in ' + formatDurationMs(batchElapsedMs);
          speed.textContent = '100% • Avg ' + formatSpeed(avgBps);
        }
      }
    }

    async function uploadFiles(files) {
      if (!files || !files.length) return;
      const hasActive = UPLOAD_TASKS.some(t => t.status === 'queued' || t.status === 'active');
      if (!hasActive) {
        clearUploadWrap();
        uploadBatchStartedAt = performance.now();
      }

      const largeTasks = [];
      const smallTasks = [];
      for (const file of files) {
        const isLarge = file.size > CHUNK_THRESHOLD_BYTES;
        const uid = makeUid('up');
        const task = {
          uid,
          file,
          name: file.name,
          total: Math.max(file.size || 0, 1),
          loaded: 0,
          status: 'queued',
          startedAt: 0,
          endedAt: 0,
          abortController: new AbortController(),
          xhrs: new Set(),
          uploadId: isLarge ? null : uid,
          isLegacy: !isLarge,
          cancelled: false,
          errorText: ''
        };
        UPLOAD_TASKS.push(task);
        if (isLarge) largeTasks.push(task);
        else smallTasks.push(task);
      }

      refreshUploadUi();
      startUploadTicker();

      let largeCursor = 0;
      let smallCursor = 0;

      async function largeFileWorker() {
        while (true) {
          const pos = largeCursor++;
          if (pos >= largeTasks.length) break;
          const task = largeTasks[pos];
          if (task.cancelled) continue;
          task.status = 'active';
          task.startedAt = performance.now();
          refreshUploadUi();

          const result = await uploadFileParallelChunked(task, uploadStreamSem, (loadedForFile) => {
            if (task.cancelled) return;
            task.loaded = Math.min(task.total, loadedForFile);
            refreshUploadUi();
          });

          if (result === 'cancelled' || task.cancelled) {
            task.status = 'cancelled';
            task.endedAt = task.endedAt || performance.now();
          } else if (result === 'ok') {
            task.loaded = task.total;
            task.status = 'done';
            task.endedAt = performance.now();
          } else {
            task.status = 'failed';
            task.endedAt = task.endedAt || performance.now();
            if (!task.errorText) task.errorText = 'Upload failed';
          }
          refreshUploadUi();
        }
      }

      async function smallFileWorker() {
        while (true) {
          const pos = smallCursor++;
          if (pos >= smallTasks.length) break;
          const task = smallTasks[pos];
          if (task.cancelled) continue;
          await uploadStreamSem.acquire();
          let result = 'failed';
          try {
            if (task.cancelled) {
              result = 'cancelled';
            } else {
              task.status = 'active';
              task.startedAt = performance.now();
              refreshUploadUi();
              result = await uploadSingleFile(task, (loadedBytes) => {
                if (task.cancelled) return;
                task.loaded = loadedBytes;
                refreshUploadUi();
              });
            }
          } finally {
            uploadStreamSem.release();
          }

          if (result === 'cancelled' || task.cancelled) {
            task.status = 'cancelled';
            task.endedAt = task.endedAt || performance.now();
          } else if (result === 'ok') {
            task.loaded = task.total;
            task.status = 'done';
            task.endedAt = performance.now();
          } else {
            task.status = 'failed';
            task.endedAt = task.endedAt || performance.now();
            if (!task.errorText) task.errorText = 'Upload failed';
          }
          refreshUploadUi();
        }
      }

      const workers = [];
      const largeWorkersCount = Math.min(MAX_CONCURRENT_LARGE_UPLOADS, largeTasks.length);
      for (let i = 0; i < largeWorkersCount; i++) workers.push(largeFileWorker());
      const smallWorkersCount = Math.min(PARALLEL_WORKERS, smallTasks.length);
      for (let i = 0; i < smallWorkersCount; i++) workers.push(smallFileWorker());

      await Promise.all(workers);
      refreshUploadUi();

      const okCount = UPLOAD_TASKS.filter(t => t.status === 'done').length;
      if (okCount > 0 && !UPLOAD_TASKS.some(t => t.status === 'queued' || t.status === 'active')) {
        const batchDur = Math.max(1, (uploadBatchEndedAt || performance.now()) - (uploadBatchStartedAt || performance.now()));
        showToast('Sent ' + okCount + ' of ' + UPLOAD_TASKS.length + ' file(s) in ' + formatDurationMs(batchDur));
      }
    }

    async function uploadFileParallelChunked(task, streamSem, onLoadedTotal) {
      const file = task.file;
      try {
        if (task.cancelled) return 'cancelled';
        const initRes = await fetch('/api/upload/init?filename=' + encodeURIComponent(file.name) + '&size=' + file.size + '&pin=' + encodeURIComponent(PIN), {
          method: 'POST',
          headers: { 'X-Arca-Drop-Pin': PIN },
          signal: task.abortController.signal
        });
        if (!initRes.ok) {
          await streamSem.acquire();
          try {
            if (task.cancelled) return 'cancelled';
            return await uploadSingleFile(task, onLoadedTotal);
          } finally {
            streamSem.release();
          }
        }
        const initData = await initRes.json();
        task.uploadId = initData.uploadId;
        if (task.cancelled) {
          fetch('/api/upload/abort?id=' + encodeURIComponent(task.uploadId) + '&silent=1&pin=' + encodeURIComponent(PIN), {
            method: 'POST',
            headers: { 'X-Arca-Drop-Pin': PIN }
          }).catch(() => {});
          return 'cancelled';
        }
        const chunkSize = initData.chunkSize || CHUNK_SIZE_BYTES;

        const slices = [];
        for (let off = 0; off < file.size; off += chunkSize) {
          slices.push({ index: slices.length, offset: off, blob: file.slice(off, Math.min(file.size, off + chunkSize)) });
        }

        let completedBytes = 0;
        const inFlight = new Map();
        let cursor = 0;

        function notify() {
          if (task.cancelled) return;
          let active = 0;
          for (const v of inFlight.values()) active += v;
          onLoadedTotal(completedBytes + active);
        }

        async function worker() {
          while (true) {
            if (task.cancelled) break;
            const idx = cursor++;
            if (idx >= slices.length) break;
            const part = slices[idx];
            await streamSem.acquire();
            try {
              if (task.cancelled) break;
              let res = await sendChunkXhr(task, part.offset, part.blob, (loaded) => {
                inFlight.set(part.index, loaded);
                notify();
              });
              if (res.status === 410 || task.cancelled) {
                task.cancelled = true;
                abortUploadTaskHandles(task);
                throw Object.assign(new Error('Cancelled by phone'), { isCancel: true });
              }
              if (!res.ok) {
                res = await sendChunkXhr(task, part.offset, part.blob, (loaded) => {
                  inFlight.set(part.index, loaded);
                  notify();
                });
              }
              inFlight.delete(part.index);
              if (res.status === 410 || task.cancelled) {
                task.cancelled = true;
                abortUploadTaskHandles(task);
                throw Object.assign(new Error('Cancelled by phone'), { isCancel: true });
              }
              if (!res.ok) throw Object.assign(new Error('HTTP ' + (res.status || 'ERR')), { status: res.status });
              completedBytes += part.blob.size;
              notify();
            } finally {
              streamSem.release();
            }
          }
        }

        await Promise.all(Array.from({ length: Math.min(PARALLEL_WORKERS, slices.length) }, () => worker()));
        if (task.cancelled) return 'cancelled';

        const completeRes = await fetch('/api/upload/complete?id=' + encodeURIComponent(task.uploadId) + '&pin=' + encodeURIComponent(PIN), {
          method: 'POST',
          headers: { 'X-Arca-Drop-Pin': PIN },
          signal: task.abortController.signal
        });
        if (completeRes.status === 410 || task.cancelled) {
          task.cancelled = true;
          return 'cancelled';
        }
        return completeRes.ok ? 'ok' : 'failed';
      } catch (err) {
        const isCancelErr = task.cancelled || (err && (err.name === 'AbortError' || err.isCancel));
        if (task.uploadId && !task.cancelled) {
          const reasonParam = isCancelErr ? '' : '&reason=failed';
          const durMs = task.startedAt ? Math.max(0, performance.now() - task.startedAt) : 0;
          fetch(
            '/api/upload/abort?id=' + encodeURIComponent(task.uploadId) +
            '&name=' + encodeURIComponent(task.name) +
            '&loaded=' + Math.round(task.loaded || 0) +
            '&total=' + Math.round(task.total || 0) +
            '&durationMs=' + Math.round(durMs) +
            reasonParam +
            '&pin=' + encodeURIComponent(PIN),
            {
              method: 'POST',
              headers: { 'X-Arca-Drop-Pin': PIN }
            }
          ).catch(() => {});
        }
        if (isCancelErr) {
          return 'cancelled';
        }
        task.errorText = (err && err.message) ? err.message : 'Upload failed';
        return 'failed';
      }
    }

    function sendChunkXhr(task, offset, blob, onLoaded) {
      return new Promise(resolve => {
        if (task.cancelled) {
          resolve({ ok: false, status: 0, aborted: true });
          return;
        }
        const xhr = new XMLHttpRequest();
        task.xhrs.add(xhr);
        xhr.open('POST', '/api/upload/chunk?id=' + encodeURIComponent(task.uploadId) + '&offset=' + offset + '&pin=' + encodeURIComponent(PIN));
        xhr.setRequestHeader('X-Arca-Drop-Pin', PIN);
        xhr.upload.onprogress = e => {
          if (e.lengthComputable) onLoaded(e.loaded);
        };
        const cleanup = () => task.xhrs.delete(xhr);
        xhr.onload = () => {
          cleanup();
          resolve({ ok: xhr.status >= 200 && xhr.status < 300, status: xhr.status, aborted: false });
        };
        xhr.onerror = () => {
          cleanup();
          resolve({ ok: false, status: xhr.status || 0, aborted: false });
        };
        xhr.onabort = () => {
          cleanup();
          resolve({ ok: false, status: 0, aborted: true });
        };
        xhr.send(blob);
      });
    }

    function uploadSingleFile(task, onLoadedBytes) {
      return new Promise(resolve => {
        if (task.cancelled) {
          resolve('cancelled');
          return;
        }
        const file = task.file;
        const xhr = new XMLHttpRequest();
        task.xhrs.add(xhr);
        const legId = task.uploadId || task.uid;
        xhr.open('POST', '/upload?filename=' + encodeURIComponent(file.name) + '&uploadId=' + encodeURIComponent(legId) + '&pin=' + encodeURIComponent(PIN));
        xhr.setRequestHeader('X-Arca-Drop-Pin', PIN);
        xhr.upload.onprogress = e => {
          if (e.lengthComputable) {
            onLoadedBytes(e.loaded);
          }
        };
        const cleanup = () => task.xhrs.delete(xhr);
        xhr.onload = () => {
          cleanup();
          if (xhr.status === 410 || task.cancelled) {
            task.cancelled = true;
            resolve('cancelled');
          } else if (xhr.status >= 200 && xhr.status < 300) {
            resolve('ok');
          } else {
            task.errorText = 'HTTP ' + xhr.status;
            resolve('failed');
          }
        };
        xhr.onerror = () => {
          cleanup();
          resolve(task.cancelled ? 'cancelled' : 'failed');
        };
        xhr.onabort = () => {
          cleanup();
          resolve('cancelled');
        };
        xhr.send(file);
      });
    }

    renderFiles();

    async function pollUpdates() {
      if (isPolling) return;
      isPolling = true;
      try {
        const res = await fetch('/api/items?pin=' + encodeURIComponent(PIN), {
          headers: { 'X-Arca-Drop-Pin': PIN }
        });
        if (!res.ok) return;
        const data = await res.json();
        if (!data || !Array.isArray(data.items)) return;

        const newItemsJson = JSON.stringify(data.items);
        const oldItemsJson = JSON.stringify(ITEMS);
        if (newItemsJson !== oldItemsJson) {
          const added = data.items.length > ITEMS.length;
          ITEMS = data.items;
          const pillText = document.getElementById('topbarPillText');
          if (pillText && data.totalSizeText) {
            pillText.textContent = data.items.length + ' items (' + data.totalSizeText + ')';
          }
          const sectionTitle = document.getElementById('sharedSectionTitle');
          if (sectionTitle) {
            sectionTitle.textContent = 'Shared from Phone (' + data.items.length + ')';
          }
          renderFiles();
          if (added) {
            showToast('Files updated from phone');
          }
        }

        if (data.sharedText !== undefined) {
          const newText = data.sharedText || '';
          if (newText !== currentSharedText) {
            currentSharedText = newText;
            const textBox = document.getElementById('sharedTextBox');
            if (textBox) {
              textBox.textContent = newText;
            }
          }
        }
      } catch (_) {
        // Ignored
      } finally {
        isPolling = false;
      }
    }

    setInterval(pollUpdates, 2000);
    window.addEventListener('focus', pollUpdates);
  </script>
</body>
</html>
        """.trimIndent()
    }

    internal fun escapeJson(raw: String): String {
        val sb = StringBuilder(raw.length + 16)
        for (ch in raw) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '<' -> sb.append("\\u003C")
                '>' -> sb.append("\\u003E")
                '&' -> sb.append("\\u0026")
                '\u2028' -> sb.append("\\u2028")
                '\u2029' -> sb.append("\\u2029")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append("\\u%04X".format(ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        return sb.toString()
    }
}

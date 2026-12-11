package com.example.autoprint

import com.example.data.model.AppSettings

/**
 * Generates the mobile-friendly HTML5 customer upload portal served directly by the Android phone.
 * Security:
 * - Owner shop name is strictly HTML-escaped and injected safely.
 * - All dynamic DOM updates use textContent (no unsafe innerHTML).
 * - Session token is embedded for API calls; PAY AT COUNTER ONLY (no online payments).
 */
object CustomerPortalHtml {

    fun htmlEscape(raw: String): String = buildString(raw.length) {
        for (ch in raw) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }

    fun buildHtml(shopName: String, token: String, settings: AppSettings): String {
        val safeShop = htmlEscape(shopName.trim())
        val safeToken = token.filter { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        val bwRate = settings.pricePerPageBw
        val colorRate = settings.pricePerPageColor
        val passportRate = settings.pricePassportSheet
        val idCardRate = settings.priceIdCardSheet

        return """
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
<title>$safeShop — Auto Print</title>
<style>
  :root {
    --primary: #155EEF;
    --primary-soft: #E8F0FE;
    --bg: #F4F7FC;
    --card: #FFFFFF;
    --ink: #0F172A;
    --muted: #64748B;
    --green: #059669;
    --amber: #D97706;
    --border: #E2E8F0;
  }
  * { box-sizing: border-box; margin: 0; padding: 0; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; }
  body { background: var(--bg); color: var(--ink); min-height: 100vh; padding-bottom: 40px; }
  header {
    background: linear-gradient(135deg, #0A3EA8, #155EEF);
    color: #fff; padding: 20px 18px 22px; text-align: center;
    box-shadow: 0 4px 16px rgba(21,94,239,0.18);
  }
  .shop-title { font-size: 22px; font-weight: 800; letter-spacing: 0.2px; }
  .shop-sub { font-size: 12.5px; opacity: 0.9; margin-top: 4px; }
  .counter-pill {
    display: inline-block; margin-top: 10px; background: rgba(255,255,255,0.18);
    border: 1px solid rgba(255,255,255,0.35); border-radius: 99px;
    padding: 5px 14px; font-size: 11.5px; font-weight: 700; letter-spacing: 0.5px;
  }
  main { max-width: 540px; margin: 16px auto; padding: 0 14px; display: flex; flex-direction: column; gap: 14px; }
  .card {
    background: var(--card); border-radius: 18px; padding: 16px;
    box-shadow: 0 4px 14px rgba(15,23,42,0.06); border: 1px solid var(--border);
  }
  .card h2 { font-size: 15px; font-weight: 700; margin-bottom: 10px; color: var(--ink); }
  .upload-zone {
    border: 2px dashed #93C5FD; background: var(--primary-soft); border-radius: 14px;
    padding: 20px 14px; text-align: center; cursor: pointer; display: block;
  }
  .upload-zone strong { display: block; color: var(--primary); font-size: 15px; margin-bottom: 4px; }
  .upload-zone span { font-size: 12.5px; color: var(--muted); }
  input[type=file] { display: none; }
  .input-text {
    width: 100%; padding: 12px 14px; border-radius: 12px; border: 1.5px solid var(--border);
    font-size: 14px; outline: none; background: #fff; color: var(--ink);
  }
  .input-text:focus { border-color: var(--primary); }
  .pill-row { display: grid; grid-template-columns: repeat(3, 1fr); gap: 8px; }
  .pill-row-2 { display: grid; grid-template-columns: repeat(2, 1fr); gap: 8px; }
  .opt-btn {
    padding: 11px 8px; border-radius: 12px; border: 1.5px solid var(--border);
    background: #fff; color: var(--ink); font-size: 13px; font-weight: 600;
    cursor: pointer; text-align: center; transition: all 0.15s;
  }
  .opt-btn small { display: block; font-size: 11px; color: var(--muted); font-weight: 500; margin-top: 2px; }
  .opt-btn.active { background: var(--primary-soft); border-color: var(--primary); color: var(--primary); }
  .opt-btn.active small { color: var(--primary); }
  .preview-box {
    background: #0F172A; border-radius: 14px; padding: 10px; text-align: center;
    min-height: 180px; display: flex; align-items: center; justify-content: center; flex-direction: column;
  }
  #previewCanvas { max-width: 100%; max-height: 290px; border-radius: 8px; background: #fff; }
  .preview-meta { color: #CBD5E1; font-size: 12px; margin-top: 8px; }
  .tool-row { display: flex; gap: 8px; flex-wrap: wrap; margin-top: 10px; }
  .tool-btn {
    flex: 1; min-width: 100px; padding: 10px; border-radius: 10px; border: 1px solid var(--border);
    background: #F8FAFC; font-weight: 600; font-size: 12.5px; cursor: pointer; color: var(--ink);
  }
  .slider-group { margin-top: 10px; display: flex; flex-direction: column; gap: 8px; }
  .slider-row { display: flex; align-items: center; justify-content: space-between; font-size: 12.5px; color: var(--muted); }
  input[type=range] { width: 100%; accent-color: var(--primary); }
  .stepper { display: flex; align-items: center; justify-content: space-between; }
  .step-controls { display: flex; align-items: center; gap: 14px; }
  .step-btn {
    width: 38px; height: 38px; border-radius: 10px; border: 1.5px solid var(--border);
    background: #fff; font-size: 20px; font-weight: 700; color: var(--primary); cursor: pointer;
  }
  .price-box {
    background: #F0FDF4; border: 1.5px solid #86EFAC; border-radius: 14px; padding: 14px;
    display: flex; justify-content: space-between; align-items: center;
  }
  .price-amount { font-size: 24px; font-weight: 800; color: var(--green); }
  .pay-banner {
    background: #FFFBEB; border: 1.5px solid #FCD34D; border-radius: 12px;
    padding: 11px 13px; font-size: 12.5px; color: #92400E; font-weight: 600; text-align: center;
    margin-top: 10px;
  }
  .submit-btn {
    width: 100%; padding: 15px; border-radius: 14px; border: none;
    background: var(--primary); color: #fff; font-size: 16px; font-weight: 700;
    cursor: pointer; margin-top: 10px; box-shadow: 0 6px 16px rgba(21,94,239,0.28);
  }
  .submit-btn:disabled { opacity: 0.5; cursor: not-allowed; }
  .hidden { display: none !important; }
  .order-token {
    font-size: 32px; font-weight: 900; color: var(--primary); letter-spacing: 2px;
    margin: 10px 0; text-align: center;
  }
  .status-pill {
    display: inline-block; padding: 6px 14px; border-radius: 99px;
    background: var(--primary-soft); color: var(--primary); font-weight: 700; font-size: 13px;
  }
  .err-msg { color: #DC2626; font-size: 13px; font-weight: 600; margin-top: 8px; text-align: center; }
</style>
</head>
<body>
<header>
  <div class="shop-title" id="shopNameHeader">$safeShop</div>
  <div class="shop-sub">Auto Print • Direct Shop Counter Printing</div>
  <div class="counter-pill">PAY AT COUNTER ONLY • NO ONLINE PAYMENT</div>
</header>

<main id="orderFormSection">
  <div class="card">
    <h2>1. Upload PDF or Photo</h2>
    <label class="upload-zone" for="fileInput">
      <strong id="uploadLabel">Tap to Choose PDF or Photo</strong>
      <span>Supports PDF, JPG, PNG, WEBP (Max 25 MB)</span>
    </label>
    <input id="fileInput" type="file" accept="application/pdf,image/jpeg,image/png,image/webp">

    <div id="backUploadWrap" class="hidden" style="margin-top:10px;">
      <label class="upload-zone" for="backFileInput" style="padding:12px;">
        <strong id="backUploadLabel">Optional: Upload ID Card Back Side</strong>
        <span>For side-by-side Front &amp; Back A4 ID layout</span>
      </label>
      <input id="backFileInput" type="file" accept="image/jpeg,image/png,image/webp">
    </div>

    <div style="margin-top:12px;">
      <input id="customerName" class="input-text" type="text" maxlength="40" placeholder="Your Name (optional, helps counter staff)">
    </div>
  </div>

  <div class="card hidden" id="previewCard">
    <h2>2. Preview, Crop, Rotate &amp; Resize</h2>
    <div class="preview-box">
      <canvas id="previewCanvas" width="320" height="420"></canvas>
      <div class="preview-meta" id="previewMeta">Document preview</div>
    </div>
    <div class="tool-row">
      <button type="button" class="tool-btn" id="rotateBtn">Rotate 90°</button>
      <button type="button" class="tool-btn" id="resetEditBtn">Reset Crop/Zoom</button>
    </div>
    <div class="slider-group">
      <div>
        <div class="slider-row"><span>Resize / Scale</span><span id="scaleVal">100%</span></div>
        <input id="scaleSlider" type="range" min="50" max="100" value="100">
      </div>
      <div>
        <div class="slider-row"><span>Crop Top / Bottom</span><span id="cropYVal">0%</span></div>
        <input id="cropYSlider" type="range" min="0" max="30" value="0">
      </div>
      <div>
        <div class="slider-row"><span>Crop Left / Right</span><span id="cropXVal">0%</span></div>
        <input id="cropXSlider" type="range" min="0" max="30" value="0">
      </div>
    </div>
  </div>

  <div class="card">
    <h2>3. Print Type &amp; Colour</h2>
    <div class="pill-row">
      <button type="button" class="opt-btn active" data-type="A4">
        A4 Print<small>₹${bwRate.toInt()}/₹${colorRate.toInt()} pg</small>
      </button>
      <button type="button" class="opt-btn" data-type="PASSPORT_PHOTO">
        Passport<small>8 Grid • ₹${passportRate.toInt()}</small>
      </button>
      <button type="button" class="opt-btn" data-type="ID_CARD">
        ID Card<small>CR80 • ₹${idCardRate.toInt()}</small>
      </button>
    </div>

    <div class="pill-row-2" style="margin-top:10px;">
      <button type="button" class="opt-btn active" data-color="BW">Black &amp; White</button>
      <button type="button" class="opt-btn" data-color="COLOR">Colour Print</button>
    </div>

    <div class="stepper" style="margin-top:14px;">
      <div>
        <div style="font-weight:700;font-size:14px;">Number of Copies</div>
        <div style="font-size:12px;color:var(--muted);" id="pagesSummary">1 page detected</div>
      </div>
      <div class="step-controls">
        <button type="button" class="step-btn" id="minusCopy">−</button>
        <strong id="copiesVal" style="font-size:18px;min-width:24px;text-align:center;">1</strong>
        <button type="button" class="step-btn" id="plusCopy">+</button>
      </div>
    </div>
  </div>

  <div class="card">
    <div class="price-box">
      <div>
        <div style="font-size:12px;font-weight:700;color:#166534;">TOTAL AMOUNT</div>
        <div style="font-size:12px;color:#15803D;" id="priceBreakdown">1 page × 1 copy</div>
      </div>
      <div class="price-amount" id="totalPrice">₹${bwRate.toInt()}</div>
    </div>
    <div class="pay-banner">PAY AT COUNTER ONLY — Show your Order ID at $safeShop counter to start printing.</div>
    <button type="button" class="submit-btn" id="submitBtn" disabled>Send Order to Shop Counter</button>
    <div class="err-msg hidden" id="errorBox"></div>
  </div>
</main>

<main id="confirmSection" class="hidden">
  <div class="card" style="text-align:center;padding:24px 18px;">
    <div style="font-size:13px;font-weight:700;color:var(--muted);">ORDER SENT TO $safeShop</div>
    <div class="order-token" id="orderCodeDisplay">EP-0000</div>
    <div class="status-pill" id="liveOrderStatus">Waiting for Counter Payment</div>
    <p style="font-size:13.5px;color:var(--muted);margin-top:12px;" id="liveOrderDetail">
      Please pay at the counter. Printing will start automatically once confirmed.
    </p>
    <div class="price-box" style="margin-top:16px;">
      <div style="font-weight:700;color:#166534;">PAY AT COUNTER ONLY</div>
      <div class="price-amount" id="confirmPrice">₹0</div>
    </div>
    <button type="button" class="submit-btn" id="newOrderBtn" style="margin-top:16px;">Place Another Print Order</button>
  </div>
</main>

<script>
(function() {
  const TOKEN = "$safeToken";
  const RATES = { bw: $bwRate, color: $colorRate, passport: $passportRate, idCard: $idCardRate };

  let selectedFile = null;
  let selectedBackFile = null;
  let previewImage = null;
  let printType = "A4";
  let colorMode = "BW";
  let copies = 1;
  let pageCount = 1;
  let rotation = 0;
  let scalePercent = 100;
  let cropX = 0;
  let cropY = 0;
  let pollTimer = null;

  const fileInput = document.getElementById("fileInput");
  const backFileInput = document.getElementById("backFileInput");
  const previewCard = document.getElementById("previewCard");
  const canvas = document.getElementById("previewCanvas");
  const ctx = canvas.getContext("2d");
  const submitBtn = document.getElementById("submitBtn");
  const errorBox = document.getElementById("errorBox");

  function showError(msg) {
    if (!msg) { errorBox.classList.add("hidden"); errorBox.textContent = ""; return; }
    errorBox.textContent = msg;
    errorBox.classList.remove("hidden");
  }

  function updatePrice() {
    let total = 0;
    let desc = "";
    if (printType === "PASSPORT_PHOTO") {
      total = RATES.passport * copies;
      desc = "Passport 8-photo sheet × " + copies + " copy(ies)";
    } else if (printType === "ID_CARD") {
      total = RATES.idCard * copies;
      desc = "ID Card A4 sheet × " + copies + " copy(ies)";
    } else {
      const rate = colorMode === "COLOR" ? RATES.color : RATES.bw;
      total = rate * pageCount * copies;
      desc = pageCount + " page(s) × " + copies + " copy(ies) (" + (colorMode === "COLOR" ? "Colour" : "B&W") + ")";
    }
    document.getElementById("pagesSummary").textContent = pageCount + " page(s) detected";
    document.getElementById("priceBreakdown").textContent = desc;
    document.getElementById("totalPrice").textContent = "₹" + (Number.isInteger(total) ? total : total.toFixed(2));
  }

  function redrawPreview() {
    if (!previewImage) return;
    const cw = 340, ch = 440;
    canvas.width = cw;
    canvas.height = ch;
    ctx.fillStyle = "#FFFFFF";
    ctx.fillRect(0, 0, cw, ch);

    const sx = previewImage.width * (cropX / 100);
    const sy = previewImage.height * (cropY / 100);
    const sw = Math.max(10, previewImage.width * (1 - (cropX * 2) / 100));
    const sh = Math.max(10, previewImage.height * (1 - (cropY * 2) / 100));

    ctx.save();
    ctx.translate(cw / 2, ch / 2);
    ctx.rotate((rotation * Math.PI) / 180);
    if (colorMode === "BW") ctx.filter = "grayscale(100%)";

    const swapped = (rotation % 180) !== 0;
    const availW = (swapped ? ch : cw) * 0.90 * (scalePercent / 100);
    const availH = (swapped ? cw : ch) * 0.90 * (scalePercent / 100);
    const fit = Math.min(availW / sw, availH / sh);
    const dw = sw * fit;
    const dh = sh * fit;
    ctx.drawImage(previewImage, sx, sy, sw, sh, -dw / 2, -dh / 2, dw, dh);
    ctx.restore();

    document.getElementById("previewMeta").textContent =
      (selectedFile ? selectedFile.name : "") + " • Rot " + rotation + "° • Scale " + scalePercent + "% • " + (colorMode === "COLOR" ? "Colour" : "B&W");
  }

  fileInput.addEventListener("change", async function() {
    showError("");
    const file = fileInput.files[0];
    if (!file) return;
    if (file.size > 25 * 1024 * 1024) {
      showError("File exceeds 25 MB limit.");
      return;
    }
    selectedFile = file;
    document.getElementById("uploadLabel").textContent = file.name;
    previewCard.classList.remove("hidden");
    submitBtn.disabled = false;

    if (file.type === "application/pdf" || file.name.toLowerCase().endsWith(".pdf")) {
      document.getElementById("previewMeta").textContent = "Inspecting PDF on shop server...";
      try {
        const fd = new FormData();
        fd.append("file", file);
        const res = await fetch("/api/inspect-pdf?t=" + encodeURIComponent(TOKEN), { method: "POST", body: fd });
        if (res.ok) {
          const data = await res.json();
          pageCount = Math.max(1, data.pageCount || 1);
          if (data.previewBase64) {
            const img = new Image();
            img.onload = function() { previewImage = img; redrawPreview(); };
            img.src = "data:image/jpeg;base64," + data.previewBase64;
          }
        }
      } catch (e) {
        pageCount = 1;
      }
    } else {
      pageCount = 1;
      const reader = new FileReader();
      reader.onload = function(ev) {
        const img = new Image();
        img.onload = function() { previewImage = img; redrawPreview(); };
        img.src = ev.target.result;
      };
      reader.readAsDataURL(file);
    }
    updatePrice();
  });

  backFileInput.addEventListener("change", function() {
    const f = backFileInput.files[0];
    if (!f) return;
    selectedBackFile = f;
    document.getElementById("backUploadLabel").textContent = "Back Side: " + f.name;
  });

  document.querySelectorAll("[data-type]").forEach(btn => {
    btn.addEventListener("click", function() {
      document.querySelectorAll("[data-type]").forEach(b => b.classList.remove("active"));
      btn.classList.add("active");
      printType = btn.getAttribute("data-type");
      document.getElementById("backUploadWrap").classList.toggle("hidden", printType !== "ID_CARD");
      updatePrice();
    });
  });

  document.querySelectorAll("[data-color]").forEach(btn => {
    btn.addEventListener("click", function() {
      document.querySelectorAll("[data-color]").forEach(b => b.classList.remove("active"));
      btn.classList.add("active");
      colorMode = btn.getAttribute("data-color");
      redrawPreview();
      updatePrice();
    });
  });

  document.getElementById("rotateBtn").addEventListener("click", function() {
    rotation = (rotation + 90) % 360;
    redrawPreview();
  });

  document.getElementById("resetEditBtn").addEventListener("click", function() {
    rotation = 0; scalePercent = 100; cropX = 0; cropY = 0;
    document.getElementById("scaleSlider").value = 100;
    document.getElementById("cropXSlider").value = 0;
    document.getElementById("cropYSlider").value = 0;
    document.getElementById("scaleVal").textContent = "100%";
    document.getElementById("cropXVal").textContent = "0%";
    document.getElementById("cropYVal").textContent = "0%";
    redrawPreview();
  });

  document.getElementById("scaleSlider").addEventListener("input", function(e) {
    scalePercent = parseInt(e.target.value, 10);
    document.getElementById("scaleVal").textContent = scalePercent + "%";
    redrawPreview();
  });

  document.getElementById("cropXSlider").addEventListener("input", function(e) {
    cropX = parseInt(e.target.value, 10);
    document.getElementById("cropXVal").textContent = cropX + "%";
    redrawPreview();
  });

  document.getElementById("cropYSlider").addEventListener("input", function(e) {
    cropY = parseInt(e.target.value, 10);
    document.getElementById("cropYVal").textContent = cropY + "%";
    redrawPreview();
  });

  document.getElementById("minusCopy").addEventListener("click", function() {
    if (copies > 1) { copies--; document.getElementById("copiesVal").textContent = String(copies); updatePrice(); }
  });
  document.getElementById("plusCopy").addEventListener("click", function() {
    if (copies < 50) { copies++; document.getElementById("copiesVal").textContent = String(copies); updatePrice(); }
  });

  submitBtn.addEventListener("click", async function() {
    if (!selectedFile) return;
    showError("");
    submitBtn.disabled = true;
    submitBtn.textContent = "Uploading to Shop Counter...";
    try {
      const fd = new FormData();
      fd.append("file", selectedFile);
      if (selectedBackFile && printType === "ID_CARD") fd.append("backFile", selectedBackFile);
      fd.append("customerName", document.getElementById("customerName").value.trim());
      fd.append("printType", printType);
      fd.append("colorMode", colorMode);
      fd.append("copies", String(copies));
      fd.append("rotation", String(rotation));
      fd.append("scalePercent", String(scalePercent));
      fd.append("cropLeft", String(cropX / 100));
      fd.append("cropRight", String(1 - cropX / 100));
      fd.append("cropTop", String(cropY / 100));
      fd.append("cropBottom", String(1 - cropY / 100));

      const res = await fetch("/api/orders?t=" + encodeURIComponent(TOKEN), { method: "POST", body: fd });
      const data = await res.json();
      if (!res.ok) throw new Error(data.error || "Upload failed");

      document.getElementById("orderFormSection").classList.add("hidden");
      document.getElementById("confirmSection").classList.remove("hidden");
      document.getElementById("orderCodeDisplay").textContent = data.orderCode;
      document.getElementById("confirmPrice").textContent = "₹" + data.totalPrice;
      startPolling(data.orderCode);
    } catch (err) {
      showError(err.message || "Could not connect to shop local server.");
      submitBtn.disabled = false;
      submitBtn.textContent = "Send Order to Shop Counter";
    }
  });

  function startPolling(orderCode) {
    if (pollTimer) clearInterval(pollTimer);
    pollTimer = setInterval(async function() {
      try {
        const res = await fetch("/api/order-status?code=" + encodeURIComponent(orderCode) + "&t=" + encodeURIComponent(TOKEN));
        if (!res.ok) return;
        const st = await res.json();
        document.getElementById("liveOrderStatus").textContent = st.statusLabel || st.status;
        document.getElementById("liveOrderDetail").textContent = st.statusDetail || "";
        if (st.status === "COMPLETED" || st.status === "REJECTED") {
          clearInterval(pollTimer);
        }
      } catch (e) {}
    }, 2500);
  }

  document.getElementById("newOrderBtn").addEventListener("click", function() {
    if (pollTimer) clearInterval(pollTimer);
    window.location.reload();
  });

  updatePrice();
})();
</script>
</body>
</html>
        """.trimIndent()
    }
}

# PulseNet India Cloud Billing, GST Compliance & GCP Deployment Runbook

> **Target Stack:** Google Cloud India (`asia-south1` Mumbai, Standard Network Tier, INR Billing) + **Cloudflare Edge** (`$0` origin egress for bulk speed tests)  
> **Tax Profiles Covered:** (1) Unregistered Individual (B2C OIDAR) • (2) GST-Registered Business (B2B 18% ITC) • (3) GST-Registered SEZ Entity (0% Zero-Rated)  
> **Regulatory Baseline:** Indian IGST/CGST Acts (SAC `998315`) & RBI Digital Payments E-Mandate Framework, 2026 (`₹15,000` AFA-free threshold)

---

## 1. Architecture Cost Split (Why Control Plane ≠ Speed-Test Data Plane)

PulseNet separates traffic into two economic planes so bandwidth spikes never trigger runaway hyperscaler bills:

| Plane | Workload | Hosting Target | Egress Profile |
| --- | --- | --- | --- |
| **Control Plane** | Google Play RTDN webhooks (`/v1/billing/rtdn`), receipt verification (`/v1/billing/verify`), PII-redacted multi-device sync (`/v1/sync/telemetry`) | **Google Cloud Run (`asia-south1` Mumbai)** | Lightweight JSON payloads — stays well inside GCP Standard Tier's `200 GiB/mo` free allowance (`$0.085/GiB` overage). |
| **Data Plane** | Multi-stream download/upload speed-test streams (`BackendEndpoints.kt`) | **Cloudflare Global Edge** | `$0` origin egress billed to your GCP account (avoids `$0.12/GB` Premium Tier or `₹1,13,952+/mo` at 10 TB). |

---

## 2. Pre-Provisioning Checklist (Prepare Before Opening GCP Console)

Gather these documents **before** creating your Google Cloud Billing Account (tax IDs are **non-retroactive** — Google will not reissue past invoices to add a GSTIN later):

1. Full legal name (individual) or registered business name.
2. Dedicated billing email address (e.g., `billing@yourdomain.in`).
3. Physical Indian `"Bill to"` address — selecting **India** binds your Seller of Record to **Google Cloud India Private Limited** in **INR** (avoiding 1%–3.5% foreign-exchange card markups and foreign-vendor RCM filings).
4. **10-character PAN** (for individuals where character 4 is `P`, ensure **Aadhaar-PAN linkage** is active).
5. **15-digit GSTIN** (Profiles 2 & 3 only) — the **first two state-code digits MUST match** your `"Bill to"` state address.
6. **Organization Verification Docs** (Profiles 2 & 3): Certificate of Incorporation, Udyam certificate, or GST registration certificate, plus an authorized executive's name, designation, and mobile number.
7. **SEZ Zero-Rated Docs** (Profile 3 only): Development Commissioner **Letter of Approval (LOA)** + **SEZ-designated GST certificate**.

---

## 3. Click-by-Click Google Cloud India Billing Setup (All 3 Tax Profiles)

### Step A: Create an INR India Billing Account
1. Open **Google Cloud Console → Billing → Manage billing accounts → Create account**.
2. Select your organization (or individual project), choose **Country: India** (this automatically assigns **Google Cloud India Private Limited** and **INR** currency).
3. Link or create a **Google Payments Profile**, enter your Indian physical `"Bill to"` address, and click **Submit and enable billing**.
4. Immediately click **Verify now** on the identity verification banner and complete verification before deploying production workloads.
5. Open **Account Management** and add a **second Billing Account Administrator** so a backup team member can authorize manual payments if a monthly invoice crosses the RBI ₹15,000 limit while the primary owner is unavailable.

### Step B: Configure Your Exact Tax Profile in Google Payments Centre
Go to **Cloud Billing → Payment settings → India tax info → Edit** (or **Google Payments Centre → Settings**) and follow the track matching your entity:

#### Track 1 — Unregistered Individual (B2C / OIDAR)
- Select **Unregistered Individual**.
- Enter your **10-character PAN** (verified against government databases; ensure Aadhaar-PAN linkage is complete).
- **Tax Treatment:** Google Cloud India charges **18% GST** (split into `9% CGST + 9% SGST` if your state matches Google's billing state, or `18% IGST` otherwise) directly on your INR invoice. As an unregistered individual, this 18% GST is a non-creditable final hosting cost.
- *Note if adding foreign USD SaaS (e.g., Render/DigitalOcean):* Foreign providers register under OIDAR (`Form GST REG-10`), add 18% IGST to your checkout/invoice, and trigger ~1%–3.5% Indian card forex markups.

#### Track 2 — GST-Registered Indian Business (B2B • 18% ITC)
- Select **Business** (or **Registered Individual** for GST-registered sole proprietors).
- Enter your **PAN** and **15-digit GSTIN**.
- **State-Code Match Check:** Confirm the first 2 digits of your GSTIN match your `"Bill to"` state. A mismatch causes Google to ignore the GSTIN for that state and break Input Tax Credit claims.
- **Tax Treatment:** Invoices carry both parties' GSTINs under SAC `998315` (`9% CGST + 9% SGST` intra-state or `18% IGST` inter-state) and populate your **GSTR-2B** for full **18% ITC** recovery.
- **TDS Note:** If you deduct TDS on Google Cloud India invoices, Google credits the withheld amount only after receiving and approving your quarterly TDS certificate.
- *If you ever pair a foreign USD provider (Render, Railway, DigitalOcean):* Even a `$6` monthly instance triggers mandatory **18% IGST Reverse Charge Mechanism (RCM)** in cash (Electronic Cash Ledger, Section 49(4)), requires a self-invoice (Section 31(3)(f)) converted per Rule 34(2), and must be reported in GSTR-3B Table `3.1(d)` and reclaimed in Table `4(A)(2)`.

#### Track 3 — GST-Registered SEZ Entity (0% Zero-Rated)
- Select **SEZ** under India tax info.
- Enter your SEZ-designated **15-digit GSTIN** matching your SEZ unit's state address.
- Upload both your **Development Commissioner Letter of Approval (LOA)** and **SEZ GST Certificate** for verification.
- **Tax Treatment:** Once approved, future billing cycles are invoiced at **0% zero-rated GST**.

---

## 4. Payment Rails & RBI 2026 E-Mandate Compliance (`₹15,000` Threshold)

Under the **RBI Digital Payments E-Mandate Framework, 2026**, cloud hosting and SaaS recurring charges remain capped at **`₹15,000` per transaction** without Additional Factor of Authentication (OTP / UPI PIN), with a mandatory **24-hour pre-debit notification**.

| Monthly GCP Bill (INR) | Recommended Payment Rail | Operational Action Required |
| --- | --- | --- |
| **≤ ₹15,000 / month** | Indian Credit Card (`Visa / Mastercard / Amex`) or **UPI AutoPay Mandate** (requires Indian bank account + `₹500–₹1,000` initial prepayment) | Runs automatically with 24h pre-debit notice. Avoid debit cards that mandate 2FA for recurring charges (they fail auto-pay). |
| **> ₹15,000 / month** | **Manual Pay Early** via **UPI QR** or **NetBanking**, or apply for **Google Cloud Invoiced Billing** (businesses ≥ 1 year old with `$40,000+` annual spend) | Approve monthly OTP promptly or pay early before the billing cycle closes to prevent service suspension. Never rely on a bank account as a backup auto-pay method (unsupported on GCP India). |

> **Important Note on Google Prepay Credits:** Prepay credits purchased in Google Payments Centre apply strictly to Gemini API in AI Studio and **cannot** pay for Google Cloud Platform or Firebase usage.

---

## 5. Deploying PulseNet Control Plane & Spend Kill-Switch (`asia-south1`)

### Step 1: Lock Account Security First
1. Enable **2-Step Verification (MFA)** on your Google Cloud Organization / Billing Admin accounts immediately.
2. Never use personal owner credentials for CI/CD deployments—use least-privilege service accounts.

### Step 2: Provision Secrets in GCP Secret Manager
Create two server-side secrets (never embed these in the Android APK):
```bash
printf '%s' "$(openssl rand -hex 32)" | gcloud secrets create pulsenet-billing-signing-secret --data-file=-
printf '%s' "$(openssl rand -hex 32)" | gcloud secrets create pulsenet-play-rtdn-token --data-file=-
```

### Step 3: Deploy Control Plane + Spend Kill-Switch (Dry-Run First)
```bash
export GCP_PROJECT_ID="your-pulsenet-project-id"
export GCP_BILLING_ACCOUNT_ID="XXXXXX-XXXXXX-XXXXXX"
export MONTHLY_BUDGET_INR="5000"
export KILL_SWITCH_ARMED="false"   # Keep false until dry-run alerts are verified!

chmod +x cloud/spend-killswitch/deploy-gcp-india.sh
./cloud/spend-killswitch/deploy-gcp-india.sh
```
Then attach the Secret Manager secrets to `pulsenet-control-plane`:
```bash
gcloud run services update pulsenet-control-plane \
  --region=asia-south1 \
  --set-secrets="PULSENET_BILLING_SIGNING_SECRET=pulsenet-billing-signing-secret:latest,PLAY_RTDN_WEBHOOK_TOKEN=pulsenet-play-rtdn-token:latest"
```

### Step 4: Arming the Spend Kill-Switch (Sandbox / Non-Critical Projects Only)
> **Warning:** Unlinking a project's billing account terminates Cloud Run, databases, and VMs immediately with no grace period, can take up to 24 hours to recover after re-enabling billing, and does not work on billing-locked projects. Only arm `KILL_SWITCH_ARMED=true` on sandbox or cost-capped environments where hard termination is preferred over overage billing.

1. Grant the kill-switch function's service account `roles/billing.admin` on the Billing Account and `roles/billing.projectManager` on the target Project.
2. Verify dry-run logs (`action: "DRY_RUN_WOULD_DISABLE_BILLING"`) by publishing a test Pub/Sub budget message.
3. Arm the circuit breaker when ready:
   ```bash
   gcloud functions deploy pulsenet-stop-billing \
     --gen2 --runtime=nodejs20 --region=asia-south1 \
     --source=./cloud/spend-killswitch --entry-point=stopBilling \
     --trigger-topic=pulsenet-billing-alerts \
     --update-env-vars="KILL_SWITCH_ARMED=true,VELOCITY_WINDOW_SECONDS=600"
   ```

### Step 5: Connect the PulseNet Android App
1. Open PulseNet → **Settings** → **Cloud Control Plane & Egress Guardrails**.
2. Toggle **Enable Multi-Device Cloud Sync** ON.
3. Paste your deployed Cloud Run HTTPS URL (e.g. `https://pulsenet-control-plane-xxxxx-el.a.run.app`) and tap **Save**.
4. Tap **Sync Now** to send a PII-redacted, HMAC-SHA256 signed telemetry batch and **Verify Plan** to check authoritative Google Play RTDN status.
5. Select your India tax profile (**Individual B2C**, **GST Business**, or **SEZ 0%**) to track estimated monthly INR spend against the RBI `₹15,000` e-mandate ceiling.

---

## 6. Local Verification Tests (Backend & Kill-Switch)
Run the built-in Node.js test suites (Node 20+, zero `npm install` required):
```bash
node --test cloud/control-plane/test/*.test.mjs
node --test cloud/spend-killswitch/test/*.test.mjs
```

# Pre-Deployment Cybersecurity Gate Policy (Strix)

From version `1.9.0` onward, **every development cycle MUST run the Strix cybersecurity agent (`usestrix/strix`) before deployment** (OCI backend/frontend sync or Android OTA APK publish):

1. **Docker + LLM Prerequisites Check:**
   - Verify Docker is running on the CI runner (`ubuntu-latest` / `standardLinux32gb` Codespace) or local workstation (`docker info`), and confirm `LLM_API_KEY` (or `NVIDIA_API_KEY`) is set cleanly in secrets/environment — never commit API keys to git.
   - Recommended NVIDIA NIM large reasoning configuration:
     - `STRIX_LLM="openai/nvidia/nemotron-3-ultra-550b-a55b"`
     - `LLM_API_BASE="https://integrate.api.nvidia.com/v1"`
     - `STRIX_API_TYPE="chat_completions"`
   - Because Android/Termux and the `952 MB` OCI micro VM lack Docker capacity, execute Strix scans inside GitHub Actions (`.github/workflows/ci-and-strix.yml`) or a `16 GB` GitHub Codespace.
2. **Pre-Deployment Scan Command:**
   - Repository / source scan before deployment:
     ```bash
     strix -n -t ./ --scan-mode quick --max-budget 10
     ```
   - Optional staging target verification when a non-production staging URL exists:
     ```bash
     strix -n -t https://<STAGING_HOST> --scan-mode quick --max-budget 10
     ```
3. **Hard Release Gate:**
   - Strix exit code `0` (zero validated critical/high vulnerabilities) is required alongside `pytest`, `npm run build`, and Gradle `testDebugUnitTest` before publishing OTA releases or updating `/opt/agentic-os/`.
   - If Strix exits with `2` (vulnerability detected) or `1` (runtime/credential failure), halt deployment, triage findings from `strix_runs/`, patch cleanly, and re-verify before deploying.

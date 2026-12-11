# Phase 1 Infrastructure Audit & Rollback Plan

**Date:** 2026-12-11  
**Region:** `ap-hyderabad-1` (`AbJH:AP-HYDERABAD-1-AD-1`)  
**Status:** Phase 1 Read-Only Audit Complete (zero host packages installed or modified yet).

---

## 1. OCI Tenancy Always Free Inventory & ₹0 Compliance

| Resource | Details | Always Free Quota Check |
| :--- | :--- | :--- |
| **Target Instance** | Self-hosted micro Linux VM (`1 OCPU` / `~1 GB RAM`) | Micro VM |
| **Shape / CPU / Arch** | **AMD / x86_64** (`2` vCPU threads / `1` core) | Always Free / Low-mem tier |
| **Public / Private IP** | `<YOUR_SERVER_IP>` · Private VPC `<PRIVATE_IP>` | Self-hosted |
| **Boot Volume Pool** | `~50 GB` root disk | Clean minimal Ubuntu |
| **Network & Subnet** | `<YOUR_VPC>` / `<YOUR_SUBNET>` | Standard VCN |
| **Firewall List** | Ingress TCP `22` (restricted), `80`, `443` | Minimal exposure |
| **Object Storage** | Optional external backup bucket | Optional |

---

## 2. Host Baseline Checklist

- **OS:** Ubuntu `24.04.5 LTS` (`Noble Numbat`), Kernel `7.0.0-1013-oracle x86_64`
- **Physical RAM (`free -m`):** `952 MiB` total · `210 MiB` used · `320 MiB` free · `449 MiB` buff/cache · **`741 MiB` available**
- **Swap:** **`0 MiB`** (no swap or zram configured yet)
- **Disk (`df -h /`):** `/dev/sda1` `48G` total · `1.2G` used · `47G` available (`3%`)
- **Python:** `Python 3.12.3` pre-installed
- **Cgroups & AppArmor:**
  - `cgroup2fs` active
  - `kernel.apparmor_restrict_unprivileged_userns = 1` *(Confirmed: `bwrap` will require targeted `/etc/apparmor.d/bwrap` profile in Phase 5/6)*
- **Listening Ports (`ss -tulpn`):** `22/tcp` (`sshd`), `111/tcp+udp` (`rpcbind` — unnecessary, should be disabled), `53` (`systemd-resolved`), `68/udp` (`systemd-networkd`)
- **Host Firewall (`iptables -S`):**
  - `INPUT` accepts `RELATED,ESTABLISHED`, `icmp`, `lo`, `22/tcp`, and `REJECT`s all else (`80`/`443` currently blocked at host `iptables` despite VCN allowing them).
  - `OUTPUT` includes `InstanceServices` chain preserving root iSCSI boot volume traffic (`169.254.0.2:3260`) — **CRITICAL: NEVER flush `iptables`; only insert `80/tcp` and `443/tcp` before the final `INPUT` `REJECT` rule.**
  - `169.254.169.254:80` (IMDS) is reachable in `InstanceServices` without `--uid-owner 0`; app SSRF guard + sandbox `--unshare-net` are mandatory.
- **Top Idle RAM Consumers:**
  - `snapd`: `~46.6 MB`
  - `oracle-cloud-agent` snap plugins (`oci-wlp` 27 MB, `runcommand` 24 MB, `agent` 21 MB, `gomon` 16.5 MB, `updater` 15.8 MB): `~104 MB`
  - Unnecessary daemons on a cloud VPS: `ModemManager` (`~13.1 MB`), `udisks2` (`~13.7 MB`), `rpcbind` (`~4 MB`, exposed port `111`).

---

## 3. Backup & Rollback Plan

1. **Host State Preservation:** Isolate all packages and runtime state under `/opt/agentic-os/` under an unprivileged `agenticos` system user.
2. **Pre-Change Snapshots on VM:** Before editing `iptables`, `sysctl`, AppArmor, or `systemd` files, save backups under `/root/baseline-backups/` (`iptables-save > /root/baseline-backups/iptables.v4.orig`, `systemctl list-unit-files --state=enabled > /root/baseline-backups/enabled-units.orig`).
3. **Host Image Backup:** Optionally snapshot the VM boot volume before major OS upgrades, or restore quickly from `deploy/setup_ubuntu.sh` + SQLite backup.
4. **Safe Local Staging Benchmark:** Memory-benchmark the backend (`FastAPI` + `Uvicorn` + `aiosqlite` + `httpx` + `Argon2id` + `Pillow`) before deploying to production.

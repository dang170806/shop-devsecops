# Báo cáo bảo mật (Nhiệm vụ 4)

Ngày thực hiện: 2026-12-05. Cụm: kind một node (`shop-cluster`).
Công cụ: Trivy (quét image), kube-bench v0.17.0 (kiểm toán CIS).

Hai loại kết quả được giữ riêng: **CVE của image** (Trivy) và **cấu hình cluster** (kube-bench).

## 1. Quét image bằng Trivy

Chính sách cổng (CI): không đạt nếu có Critical, hoặc `Risk Score = 10×Critical + 5×High + 1×Medium ≥ 10`.

| Image | Critical | High | Medium | Risk Score | Cổng |
|---|---|---|---|---|---|
| `shop-devsecops:v0.0.4` (quét 2026-12-05) | 0 | 10 | 22 | 72 | Không đạt |
| `shop-devsecops:v0.0.5` (CI phát hành + quét local) | 0 | 0 | 0 | 0 | Đạt |

**Nguyên nhân và cách xử lý.** Cả 10 lỗ hổng High của `v0.0.4` thuộc gói hệ điều hành
Alpine (`busybox`, `openssl`/`libssl3`/`libcrypto3`, `libfontenc`, `ssl_client`) và đều
đã có bản vá. `v0.0.4` đã qua cổng khi phát hành nhưng không còn đạt sau đó vì CVE mới
được công bố. Phát hành lại thành `v0.0.5` (Dockerfile có `apk upgrade --no-cache`)
cập nhật các gói và loại bỏ toàn bộ lỗ hổng, không cần sửa mã.

**Bài học:** image đã qua cổng vẫn có thể thành không đạt theo thời gian; cần quét lại
định kỳ và cập nhật image nền.

## 2. Kiểm toán cấu hình cluster bằng kube-bench

Phạm vi: node control-plane của cụm kind, tại thời điểm chạy.
Job: `deploy/k8s-plain/kube-bench-job.yaml` (namespace riêng `security-audit`).

| | PASS | FAIL | WARN | INFO |
|---|---|---|---|---|
| Trước khắc phục | 63 | 12 | 56 | 0 |
| Sau khắc phục | 65 | 10 | 56 | 0 |

**Đã khắc phục (2 mục):** 4.1.1 và 4.1.9, đặt quyền tệp cấu hình kubelet về 600 bằng
`chmod` trong node.

### FAIL còn lại (10 mục)

| Mã | Nội dung | Quyết định | Lý do |
|---|---|---|---|
| 1.1.12 | Thư mục dữ liệu etcd thuộc `etcd:etcd` | Chấp nhận rủi ro | kubeadm/kind chạy etcd bằng root |
| 1.2.5 | `--kubelet-certificate-authority` | Chấp nhận rủi ro | Cần CA cho kubelet, cấu hình sai làm mất `logs`/`exec` |
| 1.2.15, 1.3.2, 1.4.1 | `--profiling=false` (API server, controller-manager, scheduler) | Chưa khắc phục | Có thể đặt qua cấu hình tạo cluster |
| 1.2.16 – 1.2.19 | Audit log của API server | Chưa khắc phục | Cần audit policy và mount; hướng mở rộng |
| 1.2.30 | `--service-account-extend-token-expiration=false` | Chưa khắc phục | Cần sửa tham số API server |

### WARN (56 mục, cần review thủ công)

WARN nghĩa là kube-bench không tự đánh giá được, không phải lỗi. Các nhóm liên quan
trực tiếp đến ứng dụng:

- **5.2.x (chính sách Pod):** Deployment `shop` có `runAsNonRoot`; Pod MySQL chưa có `securityContext`.
- **5.3.2 (NetworkPolicy):** chưa có.
- **5.4.1, 5.4.2 (Secret):** Secret truyền qua biến môi trường và tạo tay, nằm ngoài GitOps.
- **5.6.x:** dùng namespace riêng `shop`; `securityContext` mới áp một phần.

Các nhóm còn lại (RBAC, xác thực, TLS, audit): chấp nhận rủi ro ở môi trường local.

## 3. Hạn chế

- Kết quả kube-bench chỉ đại diện cho node đã quét, tại thời điểm chạy.
- kube-bench không kiểm tra cấu hình từng Pod; phần đó rà soát thủ công.
- kube-bench cần cluster nên không chạy trong GitHub Actions như Trivy.
- Các thay đổi `chmod` trong node kind mất khi tạo lại cluster.

## 4. Chạy lại

```powershell
# Trivy (image đang chạy trong cluster)
$img = kubectl -n shop get deploy shop -o jsonpath='{.spec.template.spec.containers[0].image}'
docker run --rm -v trivy-cache:/root/.cache/ -v "${PWD}/artifacts/security:/out" `
  aquasec/trivy:latest image --scanners vuln --severity CRITICAL,HIGH,MEDIUM `
  --format json --output /out/trivy-result.json $img

# kube-bench
kubectl apply -f deploy/k8s-plain/kube-bench-job.yaml
kubectl -n security-audit wait --for=condition=complete job/kube-bench --timeout=180s
kubectl -n security-audit logs job/kube-bench | Out-File -Encoding utf8 artifacts/security/kube-bench.json
```
# shop-devsecops

[![CI Fast Feedback](https://github.com/dang170806/shop-devsecops/actions/workflows/ci-fast-feedback.yml/badge.svg)](https://github.com/dang170806/shop-devsecops/actions/workflows/ci-fast-feedback.yml)
[![CI Security Gate](https://github.com/dang170806/shop-devsecops/actions/workflows/ci-security-gate.yml/badge.svg)](https://github.com/dang170806/shop-devsecops/actions/workflows/ci-security-gate.yml)
[![CI Package Release](https://github.com/dang170806/shop-devsecops/actions/workflows/ci-packaging-release.yml/badge.svg)](https://github.com/dang170806/shop-devsecops/actions/workflows/ci-packaging-release.yml)

Pipeline CI/CD tích hợp kiểm tra bảo mật tự động (DevSecOps) cho một ứng dụng web Spring Boot, đóng gói bằng Docker và phát hành lên GitHub Container Registry. Đây là đồ án Project 1, trọng tâm là **pipeline và bảo mật chuỗi cung ứng**, không phải nghiệp vụ của ứng dụng.

> **Về ứng dụng:** phần code Java được tái sử dụng từ một template quản lý bất động sản (package `com.devon.building`, entity `Building`, `Customer`, `Transaction`) và được dùng làm ứng dụng mẫu để chạy pipeline. Phần có giá trị của repo nằm ở `Dockerfile`, `compose.yaml` và thư mục `.github/`.

## Mục lục

1. [Tổng quan kiến trúc](#tổng-quan-kiến-trúc)
2. [Công nghệ sử dụng](#công-nghệ-sử-dụng)
3. [Chạy ứng dụng ở máy local](#chạy-ứng-dụng-ở-máy-local)
4. [Biến môi trường](#biến-môi-trường)
5. [Docker image](#docker-image)
6. [Kiểm thử](#kiểm-thử)
7. [Pipeline CI/CD](#pipeline-cicd)
8. [Security gate và mô hình chấm điểm rủi ro](#security-gate-và-mô-hình-chấm-điểm-rủi-ro)
9. [Nhiệm vụ 4: kiểm toán CIS và báo cáo bảo mật](#nhiệm-vụ-4-kiểm-toán-cis-và-báo-cáo-bảo-mật)
10. [Nhiệm vụ 5: giám sát và diễn tập sự cố](#nhiệm-vụ-5-giám-sát-và-diễn-tập-sự-cố)
11. [Quy trình phát hành](#quy-trình-phát-hành)
12. [Biện pháp bảo mật chuỗi cung ứng](#biện-pháp-bảo-mật-chuỗi-cung-ứng)
13. [Cấu trúc thư mục](#cấu-trúc-thư-mục)
14. [Lộ trình](#lộ-trình)
15. [Xử lý sự cố thường gặp](#xử-lý-sự-cố-thường-gặp)

## Tổng quan kiến trúc

```mermaid
flowchart LR
    Dev["Developer"] -->|"push feature/**, dev/**"| FF["CI Fast Feedback"]
    Dev -->|"pull request / push main"| SG["CI Security Gate"]
    Dev -->|"git tag v*"| REL["CI Package Release"]
    REL -->|"gate pass"| GHCR[("ghcr.io")]
    GHCR --> ARGO["Argo CD"]
    ARGO --> K8S["Kubernetes local"]
    K8S --> KB["kube-bench CIS audit"]
    K8S --> PROM["Prometheus"]
    PROM --> GRAF["Grafana dashboards + alerts"]
```

Ba workflow tách theo thời điểm kích hoạt: phản hồi nhanh khi đang code, kiểm tra bảo mật đầy đủ trước khi vào `main`, và đóng gói phát hành khi gắn tag. Image chỉ được đẩy lên registry khi toàn bộ test và security gate đã qua.

## Công nghệ sử dụng

| Thành phần | Công nghệ |
|---|---|
| Ứng dụng | Java 17, Spring Boot 4.0.x, Spring Data JPA, Spring Security (OAuth2 Google/GitHub), Thymeleaf, Actuator |
| Cơ sở dữ liệu | MySQL 8.4 (chạy bằng Docker Compose) |
| Build | Maven (Maven Wrapper `mvnw`) |
| Container | Docker, Docker Compose |
| CI/CD | GitHub Actions |
| Lint Dockerfile | Hadolint |
| Quét lỗ hổng image | Trivy |
| Kiểm tra CIS Kubernetes | kube-bench 0.16.0 |
| Giám sát local | Prometheus, Grafana qua kube-prometheus-stack 93.2.2 |
| Test | JUnit 5, Mockito, Spring MockMvc, Testcontainers |
| Registry | GitHub Container Registry (`ghcr.io`) |
| Cập nhật phụ thuộc | Dependabot (GitHub Actions và Docker) |

## Chạy ứng dụng ở máy local

**Yêu cầu:** Docker (đang chạy), JDK 17. Không cần cài Maven vì đã có `mvnw`.

Dockerfile chỉ copy file `target/app.jar` có sẵn, nên **phải build JAR trước khi build image**.

```powershell
# 1. Tạo file cấu hình từ mẫu rồi điền giá trị
Copy-Item .env.example .env

# 2. Build JAR (bỏ qua test cho nhanh)
.\mvnw package -DskipTests

# 3. Build image và chạy cả ứng dụng lẫn MySQL
docker compose up --build
```

Trên Linux/macOS dùng `cp .env.example .env` và `./mvnw`.

Ứng dụng chạy tại `http://localhost:9095`. Dừng và dọn dẹp:

```powershell
docker compose down        # giữ lại dữ liệu MySQL
docker compose down -v     # xoá cả volume, lần chạy sau nạp lại backupdb.sql
```

Dữ liệu ban đầu lấy từ `backupdb.sql`, chỉ được nạp **một lần** khi volume còn trống. Muốn nạp lại thì phải dùng `down -v`.

## Biến môi trường

Sao chép `.env.example` thành `.env` (file này đã nằm trong `.gitignore` và `.dockerignore`, không bao giờ commit).

| Biến | Bắt buộc | Mô tả |
|---|---|---|
| `APP_PORT` | Không | Cổng công bố ra máy host, mặc định `9095` |
| `DB_NAME` | Có | Tên database |
| `DB_USER` | Có | User ứng dụng của MySQL, **không được đặt là `root`** |
| `DB_PASSWORD` | Có | Mật khẩu của `DB_USER` |
| `DB_ROOT_PASSWORD` | Có | Mật khẩu root của MySQL, nên khác `DB_PASSWORD` |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | Để đăng nhập Google | Tạo OAuth client ở Google Cloud Console |
| `GITHUB_CLIENT_ID`, `GITHUB_CLIENT_SECRET` | Để đăng nhập GitHub | Tạo OAuth App ở GitHub Developer settings |

Redirect URI khi tạo OAuth client: `http://localhost:9095/login/oauth2/code/google` và `http://localhost:9095/login/oauth2/code/github`.

Compose dùng cú pháp `${BIEN:?thông báo}` cho các biến bắt buộc, nên thiếu biến sẽ báo lỗi rõ ràng ngay khi chạy.

## Docker image

`Dockerfile` chỉ có một stage chạy, JAR được build trước ở bước Maven:

```dockerfile
FROM eclipse-temurin:17-jre-alpine-3.24@sha256:...   # ghim theo digest
RUN addgroup -S app && adduser -S app -G app
COPY --chown=app:app target/app.jar /app/app.jar
USER app                                              # không chạy bằng root
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
```

Các quyết định thiết kế:

- **Chạy bằng user không phải root.** Cần thiết khi triển khai lên Kubernetes với `runAsNonRoot`.
- **Ghim base image theo digest.** Kết quả quét Trivy ổn định giữa các lần chạy; Dependabot sẽ đề xuất cập nhật digest định kỳ.
- **Image chạy là JRE alpine**, không chứa Maven hay source, nên nhỏ và ít lỗ hổng hơn.
- **JAR trong image chính là JAR đã qua test.** Trong CI, `mvnw verify` chạy xong mới build image, nên image không được build từ thứ chưa kiểm thử.
- `.dockerignore` loại `.git`, `.env*`, `*.sql` và `target/` (trừ `target/app.jar`) khỏi build context.
- `-XX:MaxRAMPercentage=75` để JVM tôn trọng giới hạn bộ nhớ của container.

## Kiểm thử

| Loại | Quy ước tên | Công cụ chạy | Ghi chú |
|---|---|---|---|
| Unit test | `*Test`, `*Tests` | Surefire (`mvnw test`) | Mockito, không chạm database thật |
| Integration test | `*IT` | Failsafe (`mvnw verify`) | MockMvc và MySQL thật qua Testcontainers |

Các integration test kế thừa `IntegrationTestBase`, lớp này khởi động một container `mysql:8.0` dùng chung cho cả lần chạy test. Các test kiểm tra phân quyền theo vai trò (MANAGER, STAFF, USER) trên các API quản trị.

```powershell
.\mvnw test      # unit test
.\mvnw verify    # unit test + integration test (đầy đủ, giống CI)
```

**Lưu ý:** Docker phải đang chạy cho cả hai lệnh, vì lớp `SpringShoppingCart2ApplicationTests` cũng dùng Testcontainers và Surefire sẽ chạy nó. Muốn chạy riêng các unit test thuần:

```powershell
.\mvnw test "-Dtest=*ServiceImplTest,ContactRequestValidationTest"
```

Chạy riêng một class integration test:

```powershell
.\mvnw verify "-Dit.test=BuildingAPIIntegrationTestIT"
```

## Pipeline CI/CD

Ba workflow trong `.github/workflows/`:

| Workflow | Kích hoạt | Các bước chính | Mục đích |
|---|---|---|---|
| **CI Fast Feedback** | Push `feature/**`, `dev/**`; PR vào `main`, `dev`; chạy tay. Chỉ khi file liên quan thay đổi (`src`, `pom.xml`, `Dockerfile`, `compose.yaml`, `.github`...) | Hadolint, build JAR, build image, kiểm tra `compose.yaml` | Báo lỗi nhanh khi đang code |
| **CI Security Gate** | PR vào `main`; push `main`; chạy tay | `mvnw verify`, build image, quét Trivy, tính điểm rủi ro, chặn nếu vượt ngưỡng | Cổng bảo mật trước khi vào `main` |
| **CI Package Release** | Push tag `v*`; chạy tay | `mvnw verify`, build image, quét Trivy, security gate, upload JAR, đẩy image lên `ghcr.io` | Phát hành |

Chi tiết đáng chú ý:

- Hadolint ở mức `failure-threshold: error`, chỉ chặn khi có lỗi mức error.
- Báo cáo Trivy (`trivy-result.json`) được upload thành artifact (giữ 14 ngày) kể cả khi gate fail, để xem lại chi tiết.
- Bảng tóm tắt từng lần chạy nằm ở tab **Summary** của run trên GitHub Actions.
- Đẩy image chỉ xảy ra khi chạy từ tag `v*`, **sau** security gate. Chạy tay không đẩy image.
- `concurrency` tránh chạy trùng: Fast Feedback và Security Gate huỷ lần chạy cũ khi có commit mới, Release thì không huỷ.

## Security gate và mô hình chấm điểm rủi ro

Mã nguồn trong `.github/scripts/`:

- `calculate_risk.sh` đếm lỗ hổng từ kết quả Trivy, tính điểm và ghi bảng tóm tắt.
- `enforce_security_gate.sh` đọc điểm và quyết định pass hoặc fail.

**Công thức:**

```text
Risk Score = 10 × Critical + 5 × High + 1 × Medium
```

**Gate FAIL khi:**

- có ít nhất 1 lỗ hổng `CRITICAL`, hoặc
- `Risk Score ≥ RISK_SCORE_THRESHOLD` (mặc định `10`, đặt ở khối `env` của workflow), hoặc
- test, build image hoặc quét Trivy không thành công.

Ví dụ minh hoạ cách tính (không phải kết quả quét thật):

| Critical | High | Medium | Score | Kết quả |
|---|---|---|---|---|
| 0 | 0 | 3 | 3 | PASS |
| 0 | 1 | 4 | 9 | PASS |
| 0 | 2 | 0 | 10 | FAIL |
| 1 | 0 | 0 | 10 | FAIL |

**Fail-closed:** thiếu file kết quả, JSON sai định dạng hoặc không đếm được lỗ hổng đều coi là `999` điểm và FAIL. Cổng không bao giờ pass chỉ vì quét lỗi. Đây là bài học từ một bản nháp đầu của script: lệnh `|| echo 0` che lỗi của `jq` làm gate luôn pass dù không đọc được kết quả.

## Nhiệm vụ 4: kiểm toán CIS và báo cáo bảo mật

Nhiệm vụ này bổ sung kiểm tra cấu hình cluster local bằng kube-bench và ghép kết quả đó với báo cáo quét image từ Trivy. Báo cáo giữ riêng hai loại kết quả: CVE của image và trạng thái kiểm tra CIS. `WARN` từ kube-bench yêu cầu người vận hành xem lại thủ công, không bị gán nhãn CVE.

Job trong [`deploy/k8s-plain/kube-bench-job.yaml`](deploy/k8s-plain/kube-bench-job.yaml) chạy trên node control-plane của cụm Linux local. Để kiểm tra file cấu hình node, job dùng `hostPID` và mount các đường dẫn host ở chế độ chỉ đọc. Vì vậy script tạo namespace `security-audit` riêng và giới hạn ngoại lệ Pod Security ở namespace đó. Kube-bench là công cụ kiểm toán chỉ đọc; không tự sửa cấu hình cluster.

Tạo báo cáo Trivy cho image đang chạy trong cluster, sau đó chạy kube-bench và ghép kết quả:

```powershell
New-Item -ItemType Directory -Force artifacts/security | Out-Null
trivy image --format json --output artifacts/security/trivy-result.json ghcr.io/dang170806/shop-devsecops:<tag-dang-chạy>
.\tools\run-kube-bench.ps1 -TrivyReport artifacts/security/trivy-result.json
```

Script lưu JSON gốc và báo cáo tổng hợp có thời gian chạy trong `artifacts/security/`. Báo cáo chặn khi Trivy có Critical, Risk Score đạt ngưỡng, hoặc kube-bench có check `FAIL`; `WARN` được đánh dấu để review thủ công. Quy tắc này là policy của đồ án, không phải thang severity chính thức của CIS.

Kube-bench audit từ node control-plane phù hợp với cụm kind một node. Nếu cụm local có nhiều worker, cần chạy audit tương ứng trên từng node trước khi kết luận phạm vi toàn cluster. Kết quả local là ảnh chụp cấu hình tại thời điểm chạy, không phải bằng chứng cho mọi node nếu chưa quét chúng.

## Nhiệm vụ 5: giám sát và diễn tập sự cố

Stack Prometheus/Grafana được quản lý bằng Argo CD riêng, dùng chart `kube-prometheus-stack` 93.2.2. Bản này được pin trong `deploy/argocd/monitoring-application.yaml`. Nó bật Prometheus, Grafana và kube-state-metrics; tắt scrape các endpoint control-plane/node không được kind phơi ra. Các scrape kubelet/cAdvisor và metrics đối tượng Kubernetes do kubelet/kube-state-metrics cấp. Trên máy có ít tài nguyên, giữ retention ngắn và RAM Prometheus 512 MiB; nếu Pod bị `OOMKilled`, tăng giới hạn trước khi diễn tập. Chart tham chiếu Secret `monitoring-grafana` tạo bằng mật khẩu ngẫu nhiên; không bật admin mặc định hoặc commit password.

Thứ tự triển khai:

1. Tạo Application giám sát: `kubectl apply -f deploy/argocd/monitoring-application.yaml`.
   Trước đó tạo Secret cục bộ; lệnh không in password ra terminal, nhưng password vẫn có trong shell history nên chỉ chạy trên máy tin cậy:
   `kubectl create namespace monitoring` (bỏ qua nếu namespace đã tồn tại), rồi `kubectl create secret generic monitoring-grafana -n monitoring --from-literal=admin-user=admin --from-literal="admin-password=$([guid]::NewGuid().ToString('N'))"`.
2. Chờ Application giám sát `Synced/Healthy`, các Pod Ready và CRD `ServiceMonitor`/`PrometheusRule` sẵn sàng. Cluster kind local phải chạy trước; đây là hai dịch vụ bổ sung, nên không nên coi thiết lập này là cấu hình production.
3. Đặt `observability.enabled: true` trong `deploy/helm/shop/values.yaml`. Argo CD chỉ đọc Git remote: phải commit/push lên nhánh `main` (và cập nhật/push image đã build nếu có đổi mã) để cụm được quản lý bởi Application `shop` thấy cấu hình mới. Mã cục bộ chưa push chưa được triển khai. Đặt `app.replicas: 2` trước demo nếu rule `ShopReplicasUnavailable` được cấu hình so với hai replica; thay đổi giá trị này cũng phải được push.

Source cấu hình Actuator xuất `/actuator/prometheus` trên cổng quản trị `9096`. Image hiện có `v0.0.5` trên GHCR được build trước thay đổi này và chỉ expose cổng `9095`; vì vậy không bật flag với image đó: probe management sẽ fail và Prometheus không có metrics app. Trước tiên build, chạy test/quét và phát hành một tag mới có Actuator; cập nhật `image.tag`, rồi mới bật `observability.enabled`. Cổng management có Service `ClusterIP` riêng và chỉ mở endpoint health/metrics read-only; không công bố ra host. Sau khi dùng image mới, thử health/readiness và scrape target trước khi diễn tập. Khi demo local bằng tag image tái sử dụng, đặt `image.pullPolicy: Always` để kind không chạy lại image cũ đã cache.

Mở Grafana trong máy local:

```powershell
kubectl port-forward -n monitoring svc/monitoring-grafana 3000:80
```

Mở `http://localhost:3000`, username `admin`. Lấy password ban đầu từ Secret:

```powershell
$encoded = (kubectl get secret -n monitoring monitoring-grafana -o jsonpath='{.data.admin-password}').Trim()
[System.Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($encoded))
```

Dashboard **Shop application overview** được nạp từ ConfigMap trong Helm chart. PrometheusRule tạo cảnh báo khi mất target metrics, thiếu replica khả dụng hoặc tỷ lệ 5xx cao. Các rule và dashboard nằm trong repo để Argo CD dựng lại được.

### Diễn tập lỗi và postmortem

Diễn tập GitOps trên local bằng cách scale ứng dụng về 0. Chỉ có thể nói Argo CD tự heal nếu Application `shop` thực sự quản lý deployment và trạng thái sync đã xác nhận; cài monitoring riêng không tạo quyền quản lý đó.

```powershell
# Chỉ chạy sau khi target Prometheus UP, app có đủ replica và shop Synced/Healthy.
kubectl scale deployment/shop -n shop --replicas=0
kubectl get deploy,pods -n shop -w
kubectl get applications.argoproj.io shop -n argocd -w
```

Theo dõi cảnh báo `ShopReplicasUnavailable` trong Grafana/Alertmanager, ghi thời điểm phát hiện và thời điểm app phục hồi. Ghi kết quả thực tế vào [`docs/incident-postmortem.md`](docs/incident-postmortem.md). Bản ghi hiện có là kiểm thử alert và rollout thủ công; chưa có self-heal.

## Quy trình phát hành

```powershell
git checkout main
git pull
git tag -a v0.0.1 -m "Mô tả ngắn về bản phát hành"
git push origin v0.0.1
```

Workflow **CI Package Release** chạy, và nếu gate pass thì image được đẩy lên registry với hai tag:

- `ghcr.io/dang170806/shop-devsecops:v0.0.1` (theo phiên bản)
- `ghcr.io/dang170806/shop-devsecops:sha-<7 ký tự đầu của commit>` (truy vết theo commit)

Image đẩy lên chính là image đã được Trivy quét, không build lại. Không dùng tag `latest`. Mỗi bản phát hành dùng số phiên bản mới (`v0.0.2`...), không dùng lại tag cũ.

Kéo image về chạy thử (sau khi package được đặt ở chế độ Public hoặc đã `docker login ghcr.io`):

```powershell
docker pull ghcr.io/dang170806/shop-devsecops:v0.0.1
```

## Biện pháp bảo mật chuỗi cung ứng

- **GitHub Actions ghim theo commit SHA**, kèm comment phiên bản; Dependabot cập nhật hằng tuần.
- **Base image và image MySQL ghim theo digest.**
- **Quyền tối thiểu:** workflow mặc định `contents: read`; riêng job phát hành thêm `packages: write`.
- `persist-credentials: false` ở bước checkout, token không còn lưu trong git config sau khi checkout.
- **Không có secret trong repo.** Thông tin nhạy cảm đọc từ biến môi trường; `.env*` bị `.gitignore` và `.dockerignore` loại. CI dùng giá trị giả (`ci-test-secret`).
- **Container không chạy bằng root.**
- **Đẩy registry bằng `GITHUB_TOKEN`** có thời hạn ngắn, không cần tạo token dài hạn.
- Cổng 3306 của MySQL không được công bố ra máy host, chỉ ứng dụng trong mạng Compose truy cập được.

## Cấu trúc thư mục

```text
.
├── .github/
│   ├── dependabot.yml                  # cập nhật GitHub Actions và Docker
│   ├── scripts/
│   │   ├── calculate_risk.sh           # tính Risk Score từ kết quả Trivy
│   │   └── enforce_security_gate.sh    # quyết định pass/fail của gate
│   └── workflows/
│       ├── ci-fast-feedback.yml
│       ├── ci-security-gate.yml
│       └── ci-packaging-release.yml
├── src/                                # mã nguồn Java và test
├── deploy/
│   ├── argocd/                          # Application cho shop và monitoring
│   ├── helm/shop/                       # app, health probes, ServiceMonitor, alert rules, dashboard
│   └── k8s-plain/                       # manifests và Job kube-bench
├── tools/                               # chạy CIS audit và ghép báo cáo
├── docs/                                # postmortem và báo cáo CIS
├── Dockerfile
├── compose.yaml                        # ứng dụng + MySQL
├── backupdb.sql                        # dữ liệu khởi tạo
├── .env.example                        # mẫu biến môi trường
├── .dockerignore
├── mvnw, mvnw.cmd, .mvn/               # Maven Wrapper
└── pom.xml
```

## Lộ trình

- [x] **Nhiệm vụ 1:** ứng dụng và Docker (Dockerfile, Compose, xử lý secret bị lộ)
- [x] **Nhiệm vụ 2:** CI pipeline, test, Hadolint, Trivy, security gate, phát hành image lên `ghcr.io`
- [x] **Nhiệm vụ 3:** triển khai Kubernetes local bằng Helm và đồng bộ GitOps qua Argo CD
- [x] **Nhiệm vụ 4:** chạy kube-bench trên node local, lưu JSON, ghép báo cáo với Trivy, áp dụng policy pass/fail và ghi nhận việc khắc phục/review
- [x] **Nhiệm vụ 5 (cấu hình và xác minh local):** kube-prometheus-stack, dashboard, metrics và alert được kiểm tra; postmortem ghi rõ chưa có bằng chứng Argo CD self-heal. Cần push image/manifest mới và đăng ký Application `shop` để hoàn tất demo GitOps end-to-end.

## Xử lý sự cố thường gặp

| Triệu chứng | Nguyên nhân và cách xử lý |
|---|---|
| `docker build` báo không tìm thấy `target/app.jar` | Chưa build JAR. Chạy `.\mvnw package -DskipTests` trước. |
| `Could not find a valid Docker environment` khi chạy test | Docker chưa chạy. Bật Docker Desktop, kiểm tra bằng `docker info`. |
| `docker compose` báo `Set DB_NAME in .env` | Chưa tạo `.env` hoặc thiếu biến bắt buộc. Xem [Biến môi trường](#biến-môi-trường). |
| MySQL báo lỗi về `MYSQL_USER` ngay khi khởi động | `DB_USER` đang đặt là `root`. Đổi sang tên khác, ví dụ `shop_app`. |
| Sửa `backupdb.sql` nhưng dữ liệu không đổi | Script khởi tạo chỉ chạy khi volume trống. Dùng `docker compose down -v`. |
| Ứng dụng không khởi động vì cấu hình OAuth | Điền giá trị tạm cho `GOOGLE_CLIENT_ID/SECRET` và `GITHUB_CLIENT_ID/SECRET` trong `.env`. Đăng nhập OAuth chỉ hoạt động khi dùng giá trị thật. |
| Gate FAIL với Risk Score cao | Mở artifact `trivy-results-*` để xem lỗ hổng. Hướng xử lý: cập nhật base image, nâng thư viện, hoặc cân nhắc điều chỉnh `RISK_SCORE_THRESHOLD`. |
| Push tag nhưng workflow Release không chạy | Tag phải bắt đầu bằng `v` và commit được gắn tag phải đã chứa file workflow hợp lệ. Kiểm tra tab Actions xem có báo `Invalid workflow file` không. |
| `Permission denied` khi chạy `./mvnw` trên Linux | File thiếu quyền thực thi. Chạy `git update-index --chmod=+x mvnw` rồi commit. |

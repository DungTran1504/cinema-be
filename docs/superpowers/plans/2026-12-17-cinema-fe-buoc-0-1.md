# cinema-fe bước 0–1 (workspace, token, phông, thương hiệu, pipe) — Kế hoạch triển khai

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Dựng repo `cinema-fe` (workspace Angular 21: 3 app + 4 lib nguồn) có style toàn cục, theme đúng từng app, `brand.ts` và 5 pipe định dạng, để bước 2 dựng component ngay.

**Architecture:** Workspace Angular CLI trống (`--create-application=false`), sinh 3 application và 4 library; các app import lib qua `paths` trong `tsconfig.json` trỏ thẳng vào mã nguồn. Token, phông và `bundle.css` của bộ bàn giao nằm trong `projects/ui/styles/` và được khai làm style toàn cục ở cả 3 app. Logic màu và định dạng là hàm thuần trong lib `ui`, có test Vitest.

**Tech Stack:** Angular 21.2.x (Node 20.19.0), Vitest (mặc định của `ng new` bản 21), angular-eslint 21.4.x, GitHub Actions.

**Spec:** `cinema-be/docs/superpowers/specs/2026-12-17-cinema-fe-design.md` (đã duyệt 17/12). Bộ bàn giao: `cinema-be/docs/design-handoff/` (sau Task 1 là `cinema-fe/docs/design/`).

## Global Constraints

- Thư mục `~/Workspace/cinema-booking/cinema-fe`, repo `DungTran1504/cinema-fe` **public**.
- Angular CLI gọi bằng `npx @angular/cli@21.2.33` khi chưa có workspace, sau đó `npx ng` (bản trong `node_modules`). **Không** dùng `ng` toàn cục (đang là bản 17).
- Node `20.19.0` (`.nvmrc`).
- Cổng dev: booking-web **4200** (bắt buộc, backend chỉ nhận `returnUrl` trỏ về 4200), cinema-admin 4201, platform-admin 4202.
- Alias lib: `@cinema/ui`, `@cinema/seat-map`, `@cinema/api-client`, `@cinema/realtime` → `projects/<lib>/src/public-api.ts`. Prefix selector của lib: `cb`.
- `data-theme`: booking-web `dark`; cinema-admin, platform-admin `light`. `<html lang="vi">`.
- Không sửa tay `tokens.css`, `bundle.css`, phông: chỉ chép nguyên từ `docs/design/`.
- Ngày giờ luôn hiển thị theo giờ Việt Nam (UTC+7, không có giờ mùa hè), **không** theo múi giờ của trình duyệt.
- Tiền: `75.000 ₫`, giữa số và `₫` là khoảng trắng không ngắt ` `.
- Git: nhánh + PR, base `main`. Commit tiếng Việt, kết thúc bằng `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. Push: `git -c credential.helper= -c 'credential.helper=!gh auth git-credential' push -u origin <nhánh>`. Chỉ merge khi người dùng nói "duyệt"/"merge".
- Comment trong code: tiếng Việt, ít, ngắn (1–2 dòng). TDD: test đỏ trước.
- Hỏi người dùng trước khi tải phần mềm ngoài danh sách đã duyệt (Angular 21, angular-eslint 21 và phụ thuộc npm của chúng) hoặc mở Docker.

## Review Focus

1. **Máy chạy ở múi giờ khác Việt Nam** (khách ở nước ngoài, CI chạy UTC): giờ suất chiếu và nhãn ngày phải giữ đúng giờ Việt Nam. Pin bằng test ở Task 5 và chạy lại bộ test với `TZ=America/Los_Angeles`.
2. **Đồng hồ giữ ghế nhận số giây lẻ hoặc âm** (`expiresAt − now` tính bằng ms): phải ra `10:00` lúc vừa giữ (làm tròn lên) và `00:00` khi đã quá hạn. Pin ở Task 5.
3. **Màu rạp không hợp lệ** (chuỗi rỗng, `red`, `#12345`): `applyBrand` không được ghi biến CSS rác lên trang; giữ nguyên màu mặc định của token. Pin ở Task 4.
4. **Xem trước màu trong một khối con** (màn Cài đặt rạp): `applyBrand(…, el)` trên phần tử con phải khai lại `--seat-mine`, `--on-seat-mine`, `--screen`, nếu không ghế "của tôi" vẫn mang màu cũ. Pin ở Task 4.
5. **Chữ tiếng Việt có dấu bị rơi sang phông dự phòng** (thiếu subset `vietnamese`): kiểm bằng `document.fonts.load(…, 'Đặt vé Hải Đăng')` ở Task 3.

---

### Task 1: Repo và workspace (3 app, 4 lib, tài liệu)

**Files:**
- Create: `cinema-fe/` (bằng `ng new`), `.nvmrc`, `CLAUDE.md`, `PROGRESS.md`, `docs/design/**` (chép)
- Create (sinh): `projects/booking-web/**`, `projects/cinema-admin/**`, `projects/platform-admin/**`, `projects/ui/**`, `projects/seat-map/**`, `projects/api-client/**`, `projects/realtime/**`
- Modify: `tsconfig.json` (`compilerOptions.paths`)
- Modify: `projects/*/src/app/app.html`, `projects/*/src/app/app.spec.ts` (3 app)
- Test: `projects/booking-web/src/app/lib-paths.spec.ts`

**Interfaces:**
- Produces: 4 alias `@cinema/*` dùng được trong mọi app; `public-api.ts` của 4 lib ban đầu chỉ có `export {};`. Task 4–5 thêm export vào `projects/ui/src/public-api.ts`.

- [ ] **Step 1: Tạo workspace trống và commit đầu trên `main`**

```bash
cd ~/Workspace/cinema-booking
npx @angular/cli@21.2.33 new cinema-fe --create-application=false --package-manager=npm --skip-git --ai-config=none
cd cinema-fe && echo "20.19.0" > .nvmrc
git init -b main
git config user.name dungtran && git config user.email dungtran1504@gmail.com
git add -A && git commit -m "Khởi tạo workspace Angular 21 trống" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
gh repo create DungTran1504/cinema-fe --public --description "Hệ thống đặt vé xem phim đa rạp — frontend (Angular)" --source . --remote origin
git -c credential.helper= -c 'credential.helper=!gh auth git-credential' push -u origin main
git switch -c feat/buoc-0-1-workspace-token
```
Expected: repo trên GitHub có 1 commit ở `main`; đang ở nhánh `feat/buoc-0-1-workspace-token`.

- [ ] **Step 2: Sinh 3 app và 4 lib**

```bash
for a in booking-web cinema-admin platform-admin; do npx ng g application $a --style=css --routing --ssr=false --zoneless --prefix=app; done
for l in ui seat-map api-client realtime; do npx ng g library $l --prefix=cb; done
```
Sau đó trong mỗi lib: xoá component mẫu được sinh và spec của nó; `projects/<lib>/src/public-api.ts` = `export {};`. Trong `tsconfig.json`, thay mọi `paths` trỏ `dist/…` bằng 4 alias ở Global Constraints. Giữ nguyên các target `build`/`test` mà `ng g library` sinh ra.

- [ ] **Step 3: Rút gọn trang mẫu của 3 app**

`app.html` = `<router-outlet />`. `app.spec.ts` chỉ còn test `'tạo được App'` (`expect(fixture.componentInstance).toBeTruthy()`), bỏ test tiêu đề chào mừng.

- [ ] **Step 4: Viết test nối lib (đỏ trước khi có alias đúng)**

`projects/booking-web/src/app/lib-paths.spec.ts`:

```ts
import * as ui from '@cinema/ui';
import * as seatMap from '@cinema/seat-map';
import * as apiClient from '@cinema/api-client';
import * as realtime from '@cinema/realtime';

describe('workspace', () => {
  it('nối được 4 thư viện qua paths', () => {
    expect([ui, seatMap, apiClient, realtime].every((m) => typeof m === 'object')).toBe(true);
  });
});
```

- [ ] **Step 5: Chạy test và build**

Run: `npx ng test booking-web --watch=false && for a in booking-web cinema-admin platform-admin; do npx ng build $a --configuration development || exit 1; done`
Expected: test PASS (2 test), 3 lần build thành công. Nếu test lỗi "Cannot find module '@cinema/…'" thì sửa `paths` ở Step 2.

- [ ] **Step 6: Chép bộ bàn giao, viết PROGRESS.md và CLAUDE.md**

```bash
cp -R ../cinema-be/docs/design-handoff docs/design
cp docs/design/PROGRESS.md PROGRESS.md
```
`CLAUDE.md` (tiếng Việt) gồm: mô tả repo 1 đoạn + link spec; bảng lệnh (`npm run start:booking|start:admin|start:platform`, `npm test`, `npm run lint`, `npm run build`; các script do Task 2 thêm); cổng dev và cách mở rạp theo tên miền con `<slug>.localhost:4200`; cấu trúc `projects/` + 4 alias; quy trình git (Global Constraints); quy tắc comment + TDD; dòng "dùng `npx ng`, không dùng `ng` toàn cục"; cuối file dán nguyên `docs/design/CLAUDE-snippet.md`. Trong `PROGRESS.md`, tích mục Bước 0.

- [ ] **Step 7: Commit**

```bash
git add -A && git commit -m "Bước 0: 3 app, 4 thư viện nguồn, tài liệu thiết kế" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 2: Cổng dev, proxy, lint, CI

**Files:**
- Create: `proxy.conf.json`, `.github/workflows/ci.yml`
- Modify: `angular.json` (target `serve` của 3 app; target `lint` do angular-eslint thêm), `package.json` (`scripts`)

**Interfaces:**
- Produces: script `start:booking`, `start:admin`, `start:platform`, `build`, `test`, `lint` mà CI và các bước sau dùng. Bước sau thêm lib nào có test thì nối vào script `test`.

- [ ] **Step 1: Proxy và cổng**

`proxy.conf.json`:

```json
{
  "/api/v1/core": { "target": "http://localhost:18081", "secure": false },
  "/api/v1/booking": { "target": "http://localhost:18082", "secure": false },
  "/ws": { "target": "http://localhost:18083", "ws": true, "secure": false }
}
```
Trong `angular.json`, `serve.options` của từng app: `"port"` theo Global Constraints, `"proxyConfig": "proxy.conf.json"`.

- [ ] **Step 2: Thêm ESLint**

Run: `npx ng add angular-eslint@21.4.0 --skip-confirmation`
Expected: mỗi project có target `lint`; `npx ng lint` không lỗi.

- [ ] **Step 3: Script trong `package.json`**

```json
"start:booking": "ng serve booking-web",
"start:admin": "ng serve cinema-admin",
"start:platform": "ng serve platform-admin",
"build": "ng build booking-web && ng build cinema-admin && ng build platform-admin",
"test": "ng test booking-web --watch=false",
"lint": "ng lint"
```

- [ ] **Step 4: CI**

`.github/workflows/ci.yml`: chạy khi `pull_request` và `push` lên `main`; một job `ci` trên `ubuntu-latest`: `actions/checkout`, `actions/setup-node` với `node-version-file: .nvmrc` và `cache: npm`, rồi `npm ci`, `npm run lint`, `npm test`, `npm run build`.
Run: `actionlint .github/workflows/ci.yml`
Expected: không in lỗi.

- [ ] **Step 5: Kiểm tên miền con và proxy**

Chạy `npm run start:booking` ở nền, chờ dòng `Local: http://localhost:4200/`, rồi:

```bash
curl -s -o /dev/null -w '%{http_code}\n' -H 'Host: may-xanh.localhost:4200' http://localhost:4200/   # mong đợi 200
curl -s http://localhost:4200/api/v1/core/public/tenant | grep -c '<app-root' # mong đợi 0 (proxy bắt, không rơi về index.html)
```
Tắt dev server đã chạy (theo id tiến trình của chính nó).

- [ ] **Step 6: Commit**

```bash
git add -A && git commit -m "Cổng dev 4200/4201/4202, proxy API và WebSocket, ESLint, CI" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 3: Style toàn cục, phông, theme từng app

**Files:**
- Create: `projects/ui/styles/tokens.css`, `projects/ui/styles/bundle.css`, `projects/ui/styles/fonts/*.woff2` (19 file)
- Modify: `angular.json` (`build.options.styles` của 3 app), `projects/*/src/index.html` (3 app)

**Interfaces:**
- Produces: mọi biến `--*` của `tokens.css` và mọi class `cb-*` của `bundle.css` có sẵn ở cả 3 app; bước 2 dựng component chỉ việc dùng class.

- [ ] **Step 1: Chép nguyên văn**

```bash
mkdir -p projects/ui/styles && cp docs/design/tokens/tokens.css projects/ui/styles/ && cp -R docs/design/tokens/fonts projects/ui/styles/fonts && cp docs/design/reference/react/bundle.css projects/ui/styles/
cmp docs/design/tokens/tokens.css projects/ui/styles/tokens.css && cmp docs/design/reference/react/bundle.css projects/ui/styles/bundle.css
```
Expected: `cmp` không in gì.

- [ ] **Step 2: Khai style và theme**

`styles` của cả 3 app theo đúng thứ tự: `projects/ui/styles/tokens.css`, `projects/ui/styles/bundle.css`, rồi `projects/<app>/src/styles.css`. Trong `index.html`: `<html lang="vi" data-theme="dark">` cho booking-web, `data-theme="light"` cho 2 app còn lại. `<title>`: `Đặt vé xem phim`, `Quản trị rạp`, `Quản trị nền tảng`.

- [ ] **Step 3: Build**

Run: `npm run build`
Expected: thành công; `dist/booking-web/browser/media/` có file `.woff2`.

- [ ] **Step 4: Kiểm trên trình duyệt bằng Playwright MCP**

Chạy `start:booking` và `start:admin`. Mở `http://localhost:4200`, đánh giá:

```js
const cs = getComputedStyle(document.documentElement);
[cs.getPropertyValue('--surface').trim(), cs.getPropertyValue('--brand').trim(),
 getComputedStyle(document.body).fontFamily.includes('Plus Jakarta Sans'),
 (await document.fonts.load('16px "Plus Jakarta Sans"', 'Đặt vé Hải Đăng')).length > 0]
```
Expected: `['#0c0e13', '#2073df', true, true]`. Ở `http://localhost:4201`: `--surface` là `#f4f5f8`. Tắt 2 dev server.

- [ ] **Step 5: Commit**

```bash
git add -A && git commit -m "Bước 1: token, phông và bundle.css làm style toàn cục; theme tối/sáng theo app" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 4: Màu thương hiệu theo rạp (`brand.ts`)

**Files:**
- Create: `projects/ui/src/lib/brand/color.ts`, `projects/ui/src/lib/brand/color.spec.ts`, `projects/ui/src/lib/brand/brand.ts`, `projects/ui/src/lib/brand/brand.spec.ts`
- Modify: `projects/ui/src/public-api.ts`, `package.json` (script `test` thêm `&& ng test ui --watch=false`)

**Interfaces:**
- Produces (`@cinema/ui`):
  - `type BrandTheme = 'dark' | 'light'`
  - `interface BrandTokens { brand: string; 'brand-hover': string; 'on-brand': string; 'brand-soft': string; 'brand-ink': string; 'focus-ring': string }`
  - `deriveBrand(input: string, theme?: BrandTheme): BrandTokens` (mặc định `'dark'`)
  - `applyBrand(input: string, theme?: BrandTheme, el?: HTMLElement): BrandTokens | null`
  - `contrast(a: string, b: string): number`, `isHexColor(s: string): boolean`
- Nguồn port: `docs/design/reference/react/color.js`. Port **từng phép tính giữ nguyên hằng số**, chỉ thêm kiểu: kết quả phải trùng từng ký tự với `tokens.css`.

- [ ] **Step 1: Viết test đỏ**

`color.spec.ts`:
- `contrast('#ffffff', '#000000')` `toBeCloseTo(21, 5)`; `contrast('#2073df', '#ffffff') >= 4.5`.
- `isHexColor`: `true` với `'#2f80ed'`, `'#F53'`; `false` với `''`, `'red'`, `'#12345'`, `'2f80ed'`.
- Hex 3 ký tự và chữ hoa cho cùng kết quả: `contrast('#F53', '#000') === contrast('#ff5533', '#000000')`.

`brand.spec.ts`, `deriveBrand` (giá trị lấy từ `tokens.css`, đã đối chiếu bằng `color.js` gốc):

```ts
const cases: [string, BrandTheme, BrandTokens][] = [
  ['#2f80ed', 'dark',  { brand: '#2073df', 'brand-hover': '#0864ce', 'on-brand': '#ffffff', 'brand-soft': '#132b4d', 'brand-ink': '#5a9eff', 'focus-ring': '0 0 0 2px #0c0e13, 0 0 0 4px #5a9eff' }],
  ['#2f80ed', 'light', { brand: '#2073df', 'brand-hover': '#0864ce', 'on-brand': '#ffffff', 'brand-soft': '#e7f1ff', 'brand-ink': '#0f67d2', 'focus-ring': '0 0 0 2px #f4f5f8, 0 0 0 4px #0f67d2' }],
  ['#f2542d', 'dark',  { brand: '#d93b0c', 'brand-hover': '#c22f00', 'on-brand': '#ffffff', 'brand-soft': '#481c12', 'brand-ink': '#ff6742', 'focus-ring': '0 0 0 2px #0c0e13, 0 0 0 4px #ff6742' }],
  ['#f2542d', 'light', { brand: '#d93b0c', 'brand-hover': '#c22f00', 'on-brand': '#ffffff', 'brand-soft': '#ffebe6', 'brand-ink': '#c73100', 'focus-ring': '0 0 0 2px #f4f5f8, 0 0 0 4px #c73100' }],
];
it.each(cases)('deriveBrand(%s, %s) khớp tokens.css', (c, t, want) => expect(deriveBrand(c, t)).toEqual(want));
```

`applyBrand`:
- `'áp lên <html>'`: `applyBrand('#f2542d', 'dark')` ⇒ `document.documentElement.style.getPropertyValue('--brand') === '#d93b0c'` và `--focus-ring` đúng như bảng; trả về đúng `BrandTokens`.
- `'áp lên khối con khai lại bí danh ghế'`: với `el = document.createElement('div')`, `applyBrand('#2f80ed', 'light', el)` ⇒ `el.style` có `--brand: #2073df`, `--seat-mine: var(--brand)`, `--on-seat-mine: var(--on-brand)`, `--screen: var(--brand)`.
- `'màu không hợp lệ thì không ghi gì'`: với `'red'`, `''`, `'#12345'` ⇒ trả `null` và `el.getAttribute('style')` vẫn `null`.
- Dọn `document.documentElement.removeAttribute('style')` trong `afterEach`.

- [ ] **Step 2: Chạy, thấy đỏ**

Run: `npx ng test ui --watch=false`
Expected: FAIL (chưa có module `./color`, `./brand`).

- [ ] **Step 3: Viết `color.ts` và `brand.ts`**

`color.ts`: `hexToRgb`, `rgbToHex`, `hexToOklch`, `oklchToHex`, `luminance`, `contrast`, `SURFACES`, `ON_LIGHT_TEXT`, `ON_DARK_TEXT` (port nguyên), cộng `isHexColor` (`/^#([0-9a-f]{3}|[0-9a-f]{6})$/i`). `brand.ts`: `deriveBrand` và `applyBrand` port nguyên; `applyBrand` gọi `isHexColor` trước, sai thì trả `null`. Export cả hai file qua `public-api.ts`.

- [ ] **Step 4: Chạy, thấy xanh**

Run: `npx ng test ui --watch=false`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add -A && git commit -m "brand.ts: suy màu thương hiệu theo rạp (port color.js) + test 2 rạp mẫu" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 5: Hàm định dạng và 5 pipe

**Files:**
- Create: `projects/ui/src/lib/format/format.ts`, `projects/ui/src/lib/format/format.spec.ts`, `projects/ui/src/lib/format/format.pipes.ts`, `projects/ui/src/lib/format/format.pipes.spec.ts`
- Modify: `projects/ui/src/public-api.ts`, `package.json` (script `test:tz`)

**Interfaces:**
- Produces (`@cinema/ui`), mọi phép tính ngày giờ theo UTC+7 cố định (`VN_OFFSET_MIN = 420`), không dùng `getHours()`/`getDay()`/`getDate()` theo giờ máy:
  - `formatVND(n: number, opts?: { unit?: boolean }): string`; `speakVND(n: number): string`
  - `formatDuration(min: number, style?: 'short' | 'long'): string`
  - `formatDayLabel(date: Date, today?: Date): { dow: string; day: string; full: string }`
  - `nextDays(n?: number, from?: Date): Date[]`: mỗi phần tử là 00:00 giờ Việt Nam của từng ngày
  - `formatClock(sec: number): string`: làm tròn **lên**, âm thì `00:00`
  - `formatTime(date: Date): string`: `HH:mm` giờ Việt Nam
  - Pipe standalone, thuần: `VndPipe` (`vnd`, tham số `unit = true`), `DurationPipe` (`duration`, `style = 'short'`), `DayLabelPipe` (`dayLabel`, `part: 'full' | 'dow' | 'day' = 'full'`), `ClockPipe` (`clock`), `TimePipe` (`time`). Pipe nhận ngày dạng `Date | string | number` (chuỗi ISO từ API); `null`/`undefined` ⇒ `''`.
- Nguồn port: `docs/design/reference/react/util.js` (`formatVND`, `speakVND`, `formatDuration`, `formatDayLabel`, `nextDays`, `formatClock`).

- [ ] **Step 1: Viết test đỏ**

`format.spec.ts`:
- `formatVND(75000) === '75.000 ₫'`; `formatVND(1234567) === '1.234.567 ₫'`; `formatVND(75000, { unit: false }) === '75.000'`; `speakVND(95000) === '95.000 đồng'`.
- `formatDuration(128) === '128 phút'`; `formatDuration(128, 'long') === '2 giờ 8 phút'`; `formatDuration(120, 'long') === '2 giờ'`; `formatDuration(45, 'long') === '45 phút'`.
- `formatClock(462) === '07:42'`; `formatClock(600) === '10:00'`; `formatClock(599.2) === '10:00'`; `formatClock(-3) === '00:00'`.
- `formatTime(new Date('2026-12-12T12:30:00Z')) === '19:30'`; `formatTime(new Date('2026-12-12T17:05:00Z')) === '00:05'`.
- `formatDayLabel(new Date('2026-12-12T12:30:00Z'), new Date('2026-12-12T01:00:00Z'))` `toEqual({ dow: 'Hôm nay', day: '12/12', full: 'T7 · 12/12' })`.
- Qua nửa đêm giờ VN: `formatDayLabel(new Date('2026-12-12T17:30:00Z'), new Date('2026-12-12T10:00:00Z'))` `toEqual({ dow: 'Ngày mai', day: '13/12', full: 'CN · 13/12' })`.
- `formatDayLabel(new Date('2026-12-15T05:00:00Z'), new Date('2026-12-12T05:00:00Z')).dow === 'T3'`.
- `nextDays(3, new Date('2026-12-12T20:00:00Z')).map((d) => d.toISOString())` `toEqual(['2026-12-12T17:00:00.000Z', '2026-12-13T17:00:00.000Z', '2026-12-14T17:00:00.000Z'])`.

`format.pipes.spec.ts`:
- `new VndPipe().transform(75000) === '75.000 ₫'`; `transform(null) === ''`.
- `new TimePipe().transform('2026-12-12T12:30:00Z') === '19:30'`.
- `new DayLabelPipe().transform('2026-12-12T12:30:00Z', 'day') === '12/12'`; với `'full'` là `'T7 · 12/12'`.
- `new ClockPipe().transform(462) === '07:42'`; `new DurationPipe().transform(128, 'long') === '2 giờ 8 phút'`.

- [ ] **Step 2: Chạy, thấy đỏ**

Run: `npx ng test ui --watch=false`
Expected: FAIL (chưa có `./format`, `./format.pipes`).

- [ ] **Step 3: Viết `format.ts` và `format.pipes.ts`**

Một hàm nội bộ `vnParts(date: Date)` cộng 420 phút rồi đọc bằng `getUTC*()` (năm, tháng, ngày, thứ, giờ, phút); mọi hàm ngày giờ đi qua nó. "Hôm nay/Ngày mai" so số ngày lịch VN của `date` và `today`. Export tất cả qua `public-api.ts`.

- [ ] **Step 4: Chạy, thấy xanh, chạy lại ở múi giờ khác**

Thêm script `"test:tz": "TZ=America/Los_Angeles ng test ui --watch=false"`.
Run: `npx ng test ui --watch=false && npm run test:tz`
Expected: cả hai PASS.

- [ ] **Step 5: Commit**

```bash
git add -A && git commit -m "Pipe vnd, duration, dayLabel, clock, time theo giờ Việt Nam" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 6: Kiểm toàn bộ, PROGRESS, mở PR

**Files:**
- Modify: `PROGRESS.md`, `.github/workflows/ci.yml` (thêm `npm run test:tz` sau `npm test`)

- [ ] **Step 1: Chạy đủ bộ kiểm**

Run: `npm run lint && npm test && npm run test:tz && npm run build`
Expected: tất cả thành công.

- [ ] **Step 2: Cập nhật `PROGRESS.md`**

Tích mục Bước 0 và 3 mục Bước 1. Ghi dưới Bước 1: thêm pipe `time` (giờ `19:30`, ngoài 4 pipe của bộ bàn giao); mọi ngày giờ theo UTC+7 cố định; `formatClock` làm tròn lên.

- [ ] **Step 3: Commit, push, mở PR**

```bash
git add -A && git commit -m "PROGRESS: xong bước 0 và 1" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
git -c credential.helper= -c 'credential.helper=!gh auth git-credential' push -u origin feat/buoc-0-1-workspace-token
gh pr create --base main --title "Bước 0–1: workspace, token, phông, màu thương hiệu, pipe" --body "<tóm tắt từng task + kết quả kiểm; dòng cuối: 🤖 Generated with [Claude Code](https://claude.com/claude-code)>"
```
Expected: PR mở được; xem trạng thái CI một lần (không chờ vòng lặp). Không merge: chờ người dùng "duyệt".

> Ngoài phạm vi kế hoạch này: `scripts/seed-dev.sh` (spec §5.7, §5.9 ghi ở bước 0) chuyển sang kế hoạch bước 4, lúc màn đầu tiên gọi API thật và có backend chạy để kiểm.

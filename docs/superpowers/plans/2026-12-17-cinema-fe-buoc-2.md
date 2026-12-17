# cinema-fe bước 2 (component nền tảng + trang /_ds) — Kế hoạch triển khai

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Dựng 16 component nhóm "Nền tảng" của lib `@cinema/ui` (Icon, Button, TextField, Select, Switch, Tabs, StatusBadge, AgeRating, Skeleton, EmptyState, ErrorState, Toast, Dialog, Drawer, BottomSheet, BrandScope) và trang `/_ds` trong booking-web hiển thị mọi biến thể ở theme tối và sáng.

**Architecture:** Mỗi component là Angular standalone, API bằng signals (`input()`, `model()`, `output()`). DOM và class `cb-*` giữ y như `docs/design/reference/react/*.jsx` để dùng thẳng `bundle.css` (đã là style toàn cục), component **không có CSS riêng**. Thành phần gắn lên phần tử gốc thật thì dùng selector thuộc tính (`svg[cbIcon]`, `button[cbButton]`, `button[cbSwitch]`); còn lại host element mang class gốc (`cb-field`, `cb-state`…), hoặc `display: contents` khi phần tử gốc thay đổi theo input.

**Tech Stack:** Angular 21.2 (zoneless), Vitest + jsdom qua `ng test`, Playwright MCP để kiểm `/_ds`.

**Spec:** `cinema-be/docs/superpowers/specs/2026-12-17-cinema-fe-design.md` §5.3–5.4. Nguồn component: `cinema-fe/docs/design/components/COMPONENTS.md`, `components/index.d.ts`, `reference/react/{Icon,controls,states,overlay,brand,admin,browse}.jsx`, `icons-data.js`.

## Global Constraints

- Repo `~/Workspace/cinema-booking/cinema-fe`, nhánh `feat/buoc-2-component-nen-tang` cắt từ `origin/main`. Gọi CLI bằng `npx ng`.
- Mọi file mới của component nằm trong `projects/ui/src/lib/<nhóm>/`, export qua `projects/ui/src/public-api.ts`. Selector/tiền tố: `cb`.
- Giữ nguyên DOM, class, thuộc tính ARIA và chữ tiếng Việt của bản React. Chữ cố định chép đúng từng ký tự: `ERROR_KINDS`, `RATINGS`, `STATUSES`, `aria-label="Đóng"`, `'Thử lại'`.
- **Không** `styles`/`styleUrl` trong component, trừ `:host { display: contents; }` khi bản React không có phần tử bọc ngoài. Không viết màu, px rời.
- Không thêm gói npm.
- Chuỗi SVG của icon là dữ liệu tĩnh trong repo: gán `innerHTML` trên phần tử `svg` qua `ElementRef` (không qua `[innerHTML]`, vì sanitizer của Angular xoá thẻ SVG).
- Id cho `aria-labelledby`/`aria-describedby`/`htmlFor` sinh theo từng instance (bộ đếm trong module), **không** dùng id cố định.
- Tiếng Việt, comment ít và ngắn; TDD: test đỏ trước. Git: nhánh + PR base `main`, commit tiếng Việt + `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`, push bằng `git -c credential.helper= -c 'credential.helper=!gh auth git-credential' push -u origin <nhánh>`, chỉ merge khi người dùng nói "duyệt".
- Test một lib: `npx ng test ui --watch=false`. Trước khi mở PR: `npm run lint && npm test && npm run test:tz && npm run build`.

## Review Focus

1. **Người dùng bàn phím mở Dialog/Drawer/BottomSheet:** focus phải vào trong lớp phủ, Tab/Shift+Tab xoay vòng bên trong, Esc đóng (trừ khi `dismissible=false` như hộp "Phiên hết hạn"), đóng thì focus trả về nút đã mở. Pin ở Task 7.
2. **Hai TextField hoặc hai Dialog trên cùng trang:** `label[for]`, `aria-describedby`, `aria-labelledby` phải trỏ đúng phần tử của chính nó, không trùng id. Pin ở Task 3 và Task 7.
3. **Tabs có `value` không khớp mục nào (hoặc chưa đặt):** vẫn phải có đúng một tab `tabindex="0"` để Tab tới được. Pin ở Task 4.
4. **Bấm nút đang `loading` (gửi đơn hai lần):** nút bị `disabled`, không phát sự kiện click. Pin ở Task 2.
5. **BrandScope đổi từ màu hợp lệ sang không hợp lệ** (Cài đặt rạp gõ dở mã màu): biến màu của lần trước phải bị gỡ, không giữ màu cũ. Pin ở Task 9.

---

### Task 1: Icon và bộ biểu tượng

**Files:**
- Create: `projects/ui/src/lib/icon/icons-data.ts`, `projects/ui/src/lib/icon/icon.ts`, `projects/ui/src/lib/icon/icon.spec.ts`, `projects/ui/src/lib/types.ts`
- Modify: `projects/ui/src/public-api.ts`

**Interfaces:**
- Produces:
  - `ICONS` (73 mục, chép nguyên `icons-data.js`, giữ dòng ghi công Lucide ISC), `type IconName = keyof typeof ICONS`.
  - `types.ts`: `type Tone = 'neutral' | 'success' | 'warning' | 'danger' | 'info' | 'brand'`, `type Rating = 'P' | 'K' | 'T13' | 'T16' | 'T18'`.
  - Directive `IconDirective`, selector `svg[cbIcon]`. Input: `name: IconName` (bắt buộc), `size = 20`, `strokeWidth = 1.75`, `label?: string`. Host: `class="cb-icon"`, `width`/`height` = size, `viewBox="0 0 24 24"`, `fill="none"`, `stroke="currentColor"`, `stroke-width`, `stroke-linecap="round"`, `stroke-linejoin="round"`, `focusable="false"`; có `label` ⇒ `role="img"` + `aria-label`, không có ⇒ `aria-hidden="true"`. Gán `innerHTML = ICONS[name] ?? ''` trong `effect`.

- [ ] **Step 1: Test đỏ** (`icon.spec.ts`, render qua một component host trong test):
  - `'vẽ path của icon'`: `<svg cbIcon name="check">` ⇒ `svg.innerHTML === ICONS.check`, `getAttribute('width') === '20'`, `aria-hidden === 'true'`, có class `cb-icon`.
  - `'có label thì đọc được'`: `label="Đóng"` ⇒ `role="img"`, `aria-label="Đóng"`, không có `aria-hidden`.
  - `'đổi name thì vẽ lại'`: đổi signal `name` từ `check` sang `x` ⇒ `innerHTML === ICONS.x`.
  - `'tên lạ không vỡ'`: ép `name` thành `'khong-co' as IconName` ⇒ `innerHTML === ''`.
  - `'có đủ icon các component dùng'`: `Object.keys(ICONS).length === 73` và có đủ: `check, x, clock, chevron-down, circle-alert, loader-circle, refresh-cw, film, wifi-off, lock, log-out, map-pin, info, circle-check, triangle-alert, hourglass, circle-x, rotate-ccw, pencil, ticket, ban, scan-line, globe, store`.
- [ ] **Step 2:** `npx ng test ui --watch=false` ⇒ FAIL (chưa có module).
- [ ] **Step 3:** Viết `icons-data.ts` (dán object từ `icons-data.js`, thêm `as const`), `types.ts`, `icon.ts`; export qua `public-api.ts`.
- [ ] **Step 4:** `npx ng test ui --watch=false` ⇒ PASS.
- [ ] **Step 5:** Commit `Icon: directive svg[cbIcon] + 73 biểu tượng Lucide`.

### Task 2: Button

**Files:** Create `projects/ui/src/lib/button/button.ts`, `button.spec.ts`; Modify `public-api.ts`

**Interfaces:**
- Consumes: `IconDirective`, `IconName`.
- Produces: `ButtonComponent`, selector `button[cbButton], a[cbButton]`. Input: `variant: 'primary' | 'secondary' | 'ghost' | 'danger' = 'secondary'`, `size: 'sm' | 'md' | 'lg' | 'xl' = 'md'`, `icon?`, `iconRight?`, `shortcut?: string`, `loading = false`, `block = false`, `iconOnly = false`, `disabled = false`, `type: 'button' | 'submit' | 'reset' = 'button'`.
  - Host class: `cb-btn cb-btn--{variant} cb-btn--{size}`, cộng `cb-btn--block`, `cb-btn--icon` (khi `iconOnly`).
  - Chỉ thẻ `<button>` mới nhận `type`, `disabled` (= `disabled || loading`), `aria-busy` (khi loading). Điều hướng dùng `<a cbButton>`; `loading`/`disabled` không dùng trên `<a>`.
  - Template theo `controls.jsx` `Button`: icon cỡ 24 (xl) / 16 (sm) / 18; loading ⇒ `<svg cbIcon name="loader-circle" class="cb-spin">` thay icon; `<span class="cb-btn__label"><ng-content/></span>` (bỏ khi `iconOnly`); `iconRight`; `shortcut` ⇒ `<span class="cb-btn__shortcut"><kbd class="cb-kbd">F2</kbd></span>`.

- [ ] **Step 1: Test đỏ** (`button.spec.ts`):
  - `'class theo biến thể và cỡ'`: `<button cbButton variant="primary" size="lg">Đặt vé</button>` ⇒ class có `cb-btn`, `cb-btn--primary`, `cb-btn--lg`; `type === 'button'`; `.cb-btn__label` có chữ `Đặt vé`.
  - `'đang tải thì khoá và không phát click'`: `[loading]="true"` + `(click)="n = n + 1"`; `button.click()` ⇒ `disabled === true`, `aria-busy === 'true'`, có `svg.cb-spin`, `n === 0`.
  - `'phím tắt hiện trên nút'`: `shortcut="F2"` ⇒ `.cb-btn__shortcut kbd.cb-kbd` có chữ `F2`.
  - `'chỉ icon'`: `icon="x" [iconOnly]="true" aria-label="Đóng"` ⇒ class `cb-btn--icon`, không có `.cb-btn__label`.
  - `'thẻ a để điều hướng'`: `<a cbButton href="/tra-cuu">` ⇒ không có thuộc tính `type`, `disabled`; có class `cb-btn`.
- [ ] **Step 2:** chạy ⇒ FAIL. **Step 3:** viết `button.ts`. **Step 4:** chạy ⇒ PASS.
- [ ] **Step 5:** Commit `Button: button/a[cbButton] với loading, phím tắt, chỉ icon`.

### Task 3: TextField và Select (khung ô nhập dùng chung)

**Files:** Create `projects/ui/src/lib/field/field.ts`, `field.spec.ts`; Modify `public-api.ts`

**Interfaces:**
- Produces:
  - `FieldComponent`, selector `cb-text-field, cb-select` (một component cho cả hai). Input: `label?`, `hint?`, `error?`, `required = false`, `size: 'sm' | 'md' | 'lg' = 'md'`, `prefixIcon?: IconName`. Host class: `cb-field cb-field--{size}`, cộng `cb-field--error` khi có `error`, `cb-field--disabled` khi ô nhập bị disabled.
  - Template theo `controls.jsx`: `label.cb-field__label[for=id]` (+ `<span class="cb-field__req" aria-hidden="true">*</span>`); `div.cb-field__control` (+ `cb-field__control--multi` khi ô là `textarea`); `span.cb-field__affix` cho `prefixIcon` (icon 18) và cho nội dung `[cbSuffix]`; ô nhập chiếu qua `<ng-content>`; ô là `select` ⇒ thêm `<svg cbIcon name="chevron-down" [size]="18" class="cb-field__chev">`; `div.cb-field__hint[id=id-h]` khi có `error` (kèm icon `circle-alert` 16) hoặc `hint`.
  - Directive `FieldInputDirective`, selector `input[cbInput], textarea[cbInput], select[cbInput]`, input `mono = false`. Host: class `cb-field__input` (+ `cb-field__input--mono`, + `cb-select` khi là select), `id` (giữ id có sẵn, không có thì sinh `cb-f<n>`), `aria-invalid="true"` khi field có `error`, `aria-describedby="<id>-h"` khi có `error` hoặc `hint`, `required` theo field. Ô nhập vẫn là phần tử gốc nên `formControlName`, `autocomplete`, `inputmode` dùng như thường.
  - Directive `FieldSuffixDirective`, selector `[cbSuffix]` (đánh dấu nội dung hậu tố).
- [ ] **Step 1: Test đỏ** (`field.spec.ts`):
  - `'nhãn nối với ô nhập'`: `<cb-text-field label="Họ tên" hint="Như trên giấy tờ"><input cbInput autocomplete="name"></cb-text-field>` ⇒ `label.htmlFor === input.id`, `input.getAttribute('aria-describedby') === input.id + '-h'`, `.cb-field__hint` có chữ `Như trên giấy tờ`, `input.autocomplete === 'name'`.
  - `'lỗi thay gợi ý'`: thêm `error="Số điện thoại chưa đúng"` ⇒ host có `cb-field--error`, `aria-invalid === 'true'`, hint hiện chữ lỗi, có `svg` icon trong `.cb-field__hint`.
  - `'hai ô không trùng id'`: 2 field trên cùng trang ⇒ 2 `input.id` khác nhau, mỗi `label.htmlFor` trỏ đúng ô của nó.
  - `'select có mũi tên'`: `<cb-select label="Cụm rạp"><select cbInput><option>Mây Xanh Quận 1</option></select></cb-select>` ⇒ select có class `cb-select`, có `svg.cb-field__chev`.
  - `'textarea'`: `<textarea cbInput>` ⇒ `.cb-field__control` có `cb-field__control--multi`.
  - `'bắt buộc'`: `[required]="true"` ⇒ có `.cb-field__req`, `input.required === true`.
- [ ] **Step 2:** FAIL. **Step 3:** viết `field.ts` (field tìm ô nhập bằng `contentChild(FieldInputDirective)`; directive đọc trạng thái field qua `inject(FieldComponent)`). **Step 4:** PASS.
- [ ] **Step 5:** Commit `TextField/Select: khung ô nhập chiếu ô gốc, id riêng từng ô`.

### Task 4: Switch và Tabs

**Files:** Create `projects/ui/src/lib/switch/switch.ts`, `switch.spec.ts`, `projects/ui/src/lib/tabs/tabs.ts`, `tabs.spec.ts`; Modify `public-api.ts`

**Interfaces:**
- Produces:
  - `SwitchComponent`, selector `button[cbSwitch]`. `checked = model(false)`, input `label?`, `description?`. Host: `type="button"`, `role="switch"`, `aria-checked`, class `cb-switch`; bấm ⇒ `checked.set(!checked())`. Template theo `controls.jsx` `Switch` (track, thumb, icon `check` cỡ 11 nét 3 khi bật, khối chữ).
  - `TabsComponent`, selector `cb-tabs`. Input `items: TabItem[]` (`interface TabItem { value: string; label: string; count?: number; icon?: IconName }`), `size: 'md' | 'lg' = 'md'`, `block = false`, `label?: string` (thành `aria-label`). `value = model<string | undefined>()`. Host: `role="tablist"`, class `cb-tabs` (+ `cb-tabs--lg`, `cb-tabs--block`).
  - Mỗi tab là `button.cb-tab[role=tab]`, có `aria-selected`; tab đang chọn `tabindex=0`, còn lại `-1`. Nếu `value` không khớp mục nào thì tab đầu nhận `tabindex=0`. Mũi tên trái/phải chọn tab kề (xoay vòng) và chuyển focus sang tab đó. Có `count` thì thêm `span.cb-tab__count`.
- [ ] **Step 1: Test đỏ**:
  - Switch `'bấm để bật tắt'`: `aria-checked` `false` → bấm → `true`; model hai chiều đổi theo; khi bật có `svg` trong `.cb-switch__thumb`.
  - Switch `'disabled không đổi'`: `<button cbSwitch disabled>` bấm ⇒ vẫn `false`.
  - Tabs `'mũi tên chuyển tab và focus'`: 2 mục `Đang chiếu`/`Sắp chiếu`, `value='dang-chieu'`; `keydown ArrowRight` trên tab đầu ⇒ `value() === 'sap-chieu'`, `document.activeElement` là tab 2, `aria-selected` đúng; `ArrowRight` lần nữa ⇒ quay về tab đầu.
  - Tabs `'value lạ vẫn Tab tới được'`: `value='khong-co'` ⇒ đúng 1 tab có `tabindex="0"` (tab đầu).
  - Tabs `'đếm'`: mục có `count: 12` ⇒ `.cb-tab__count` có chữ `12`.
- [ ] **Step 2:** FAIL. **Step 3:** viết 2 file. **Step 4:** PASS.
- [ ] **Step 5:** Commit `Switch và Tabs: điều khiển bằng bàn phím, tabindex luân phiên`.

### Task 5: StatusBadge và AgeRating

**Files:** Create `projects/ui/src/lib/badge/status-badge.ts`, `status-badge.spec.ts`, `projects/ui/src/lib/rating/age-rating.ts`, `age-rating.spec.ts`; Modify `public-api.ts`

**Interfaces:**
- Produces:
  - `STATUSES: Record<string, [Tone, IconName, string]>`, chép đủ 16 mục của `admin.jsx`.
  - `StatusBadgeComponent`, selector `cb-status-badge`, `:host { display: contents }`. Input: `status?`, `tone?: Tone`, `icon?: IconName | null` (`null` = bỏ icon, `undefined` = icon theo status), `size: 'md' | 'lg' = 'md'`. Vẽ `span.cb-badge` (+ `cb-badge--{tone}` khi tone ≠ neutral, + `cb-badge--lg`), icon cỡ 14 nét 2.25, chữ = nội dung chiếu vào (dùng nội dung mặc định của `ng-content` làm dự phòng) → nhãn trong STATUSES → chính `status`.
  - `RATINGS: Record<Rating, { short: string; text: string }>` (chép nguyên `browse.jsx`).
  - `AgeRatingComponent`, selector `cb-age-rating`, `:host { display: contents }`. Input: `rating: Rating = 'P'`, `size: 'md' | 'lg' = 'md'`, `showText = false`, `tooltip = true`. Theo `browse.jsx` `AgeRating`: `span.cb-rating.cb-rating--{rating thường}`, `aria-label="Phân loại {rating}"`; có tooltip ⇒ `role="button"`, `tabindex=0`, `aria-describedby` trỏ `span.cb-tip[role=tooltip]` (id riêng) có `<strong>{rating} · {short}</strong>{text}`; bấm bật/tắt `data-open`, blur hoặc Esc thì tắt. `showText` ⇒ bọc trong `span.cb-rating-desc` kèm `short`.
- [ ] **Step 1: Test đỏ**:
  - `'trạng thái có sẵn'`: `status="paid"` ⇒ `.cb-badge.cb-badge--success`, có svg, chữ `Đã thanh toán`.
  - `'neutral không thêm class tone'`: `status="cancelled"` ⇒ class đúng `cb-badge` (không có `cb-badge--neutral`), chữ `Đã hủy`.
  - `'nội dung chiếu vào thắng nhãn mặc định'`: `<cb-status-badge status="online">Web</cb-status-badge>` ⇒ chữ `Web`, class `cb-badge--brand`.
  - `'icon null thì bỏ'`: `status="paid" [icon]="null"` ⇒ không có svg.
  - AgeRating `'chú giải khi bấm và Esc'`: `rating="T13"` ⇒ class `cb-rating--t13`, tooltip có chữ `T13 · Từ đủ 13 tuổi`; bấm ⇒ có `data-open`; `keydown Escape` ⇒ mất `data-open`.
  - AgeRating `'showText'`: `rating="K" [showText]="true"` ⇒ có `.cb-rating-desc` chứa `Dưới 13 tuổi, có người giám hộ`.
- [ ] **Step 2:** FAIL. **Step 3:** viết. **Step 4:** PASS.
- [ ] **Step 5:** Commit `StatusBadge và AgeRating: nhãn trạng thái, phân loại tuổi có chú giải`.

### Task 6: Skeleton, EmptyState, ErrorState

**Files:** Create `projects/ui/src/lib/state/skeleton.ts`, `empty-state.ts`, `error-state.ts`, `state.spec.ts`; Modify `public-api.ts`

**Interfaces:**
- Produces:
  - `SkeletonComponent`, selector `cb-skeleton`, `:host { display: contents }`. Input: `shape: 'text' | 'rect' | 'circle' = 'text'`, `width?: string`, `height?: string`, `lines?: number`, `radius?: string`. Theo `states.jsx`: có `lines` ⇒ `span.cb-skel-lines[aria-hidden=true]` gồm `lines` span `cb-skel cb-skel--text`, dòng cuối rộng `60%`; không có ⇒ một `span.cb-skel.cb-skel--{shape}[aria-hidden=true]`, width mặc định `100%` khi là text. `rect` không có class riêng trong `bundle.css` (chỉ `cb-skel` + kích thước), vẫn thêm `cb-skel--rect` như bản React.
  - `EmptyStateComponent`, selector `cb-empty-state`. Host class `cb-state` (+ `cb-state--compact`). Input: `icon: IconName = 'film'`, `title` (bắt buộc), `description?`, `compact = false`. Nút hành động chiếu qua `[cbActions]` vào `div.cb-state__actions` (chỉ vẽ div khi có).
  - `ERROR_KINDS` chép nguyên 5 mục (`error`, `offline`, `forbidden`, `session`, `notfound`).
  - `ErrorStateComponent`, selector `cb-error-state`. Host `role="alert"`, class `cb-state` (+ `cb-state--{tone}` khi tone ≠ neutral, + compact). Input: `kind: keyof typeof ERROR_KINDS = 'error'`, `icon?`, `title?`, `description?`, `showRetry = false`, `retryLabel = 'Thử lại'`, `compact = false`. Output `retry`. `showRetry` ⇒ nút `button.cb-btn.cb-btn--secondary.cb-btn--md` có icon `refresh-cw` 18 và `<span>{retryLabel}</span>`.
  - `ActionsSlotDirective`, selector `[cbActions]` (dùng chung cho Task 6, 7).
- [ ] **Step 1: Test đỏ** (`state.spec.ts`):
  - `'skeleton nhiều dòng'`: `[lines]="3"` ⇒ 3 `.cb-skel--text`, phần tử cuối có `style.width === '60%'`, khối ngoài `aria-hidden="true"`.
  - `'empty state'`: `title="Chưa có suất chiếu"` ⇒ host có `cb-state`, `h3.cb-state__title` đúng chữ; không truyền `[cbActions]` ⇒ không có `.cb-state__actions`.
  - `'error mất mạng'`: `kind="offline"` ⇒ class `cb-state--warning`, tiêu đề `Mất kết nối mạng`, `role="alert"`.
  - `'thử lại'`: `[showRetry]="true"` + `(retry)` ⇒ bấm nút `Thử lại` thì output phát 1 lần.
  - `'neutral'`: `kind="forbidden"` ⇒ không có class `cb-state--neutral`.
- [ ] **Step 2:** FAIL. **Step 3:** viết. **Step 4:** PASS.
- [ ] **Step 5:** Commit `Skeleton, EmptyState, ErrorState`.

### Task 7: Lớp phủ — Dialog, Drawer, BottomSheet

**Files:** Create `projects/ui/src/lib/overlay/modal.ts`, `dialog.ts`, `drawer.ts`, `bottom-sheet.ts`, `overlay.spec.ts`; Modify `public-api.ts`

**Interfaces:**
- Consumes: `ActionsSlotDirective` (Task 6), `IconDirective`.
- Produces:
  - `ModalDirective`, selector `[cbModal]`, đặt trên khung hộp thoại. Input `cbModalContained = false`, `cbModalDismissible = true`; output `cbModalDismiss`. Hành vi như `useModal` trong `overlay.jsx`:
    - Lúc khởi tạo, nếu không `contained`: nhớ `document.activeElement`, focus phần tử `[data-autofocus]`, không có thì focus phần tử focus được đầu tiên (`FOCUSABLE` chép nguyên).
    - Nghe `keydown` trên `document`: Esc ⇒ phát `cbModalDismiss` nếu `dismissible`; Tab/Shift+Tab xoay vòng trong khung.
    - Lúc huỷ: gỡ listener và trả focus về phần tử đã nhớ (nếu không `contained`).
  - `FooterSlotDirective`, selector `[cbFooter]`.
  - `DialogComponent`, selector `cb-dialog`, `:host { display: contents }`. Input: `open = true`, `tone: 'neutral' | 'success' | 'warning' | 'danger' | 'info' = 'neutral'`, `icon?`, `title` (bắt buộc), `description?`, `dismissible = true`, `contained = false`. Output `close`. DOM theo `overlay.jsx` `Dialog`: `div.cb-layer.cb-dialog-layer` (+ `cb-layer--contained`) › `div.cb-scrim` (bấm ⇒ `close` nếu dismissible) + khung `role` = `alertdialog` khi tone danger/warning, ngược lại `dialog`, `aria-modal="true"`, `aria-labelledby` / `aria-describedby` trỏ id riêng của instance. Nút đóng `button.cb-iconbtn.cb-dialog__close[aria-label=Đóng]` chỉ có khi dismissible. Icon mặc định theo tone: `TONE_ICON` chép nguyên. Nội dung chiếu vào `div.cb-dialog__body`; `[cbActions]` vào `div.cb-dialog__actions`.
  - `DrawerComponent`, selector `cb-drawer`, `:host { display: contents }`. Input: `open = true`, `title`, `subtitle?`, `width?: string`, `contained = false`. Output `close`. DOM theo `Drawer`: `aside.cb-drawer[role=dialog][aria-modal=true][aria-label=title]`; `[cbFooter]` vào `div.cb-drawer__foot`.
  - `BottomSheetComponent`, selector `cb-bottom-sheet`, `:host { display: contents }`. Input: `open = true`, `title`, `contained = false`. Output `close`. DOM theo `BottomSheet` (có `div.cb-sheet__handle[aria-hidden=true]`); `[cbFooter]` vào `div.cb-sheet__foot`.
- [ ] **Step 1: Test đỏ** (`overlay.spec.ts`, host test có nút "Mở" focus sẵn rồi bật `open`):
  - `'mở thì focus vào trong, đóng thì trả focus'`: mở Dialog có 2 nút trong `[cbActions]` ⇒ `activeElement` nằm trong `.cb-dialog`; đặt `open=false` ⇒ `activeElement` là nút "Mở".
  - `'Tab xoay vòng'`: focus nút cuối, phát `keydown Tab` trên document ⇒ `activeElement` là phần tử focus được đầu tiên; `Shift+Tab` ở phần tử đầu ⇒ về nút cuối.
  - `'Esc đóng'`: `keydown Escape` ⇒ `close` phát 1 lần.
  - `'không đóng được'`: `[dismissible]="false"` ⇒ không có `.cb-dialog__close`; Esc và bấm `.cb-scrim` không phát `close`.
  - `'role theo tone'`: `tone="danger"` ⇒ `role="alertdialog"`; `tone="info"` ⇒ `role="dialog"`.
  - `'hai dialog không trùng id'`: 2 dialog cùng lúc ⇒ `aria-labelledby` của mỗi khung trỏ tới `h2.cb-dialog__title` của chính nó, 2 id khác nhau.
  - `'drawer và sheet'`: Drawer `title="Đơn MX7K2Q9P"` ⇒ `aside.cb-drawer[aria-label="Đơn MX7K2Q9P"]`, Esc ⇒ `close`; BottomSheet có `.cb-sheet__handle`; `[cbFooter]` nằm trong `.cb-sheet__foot`.
  - `'contained không cướp focus'`: `[contained]="true"` ⇒ có `cb-layer--contained`, `activeElement` vẫn là nút "Mở".
- [ ] **Step 2:** FAIL. **Step 3:** viết 4 file. **Step 4:** PASS.
- [ ] **Step 5:** Commit `Dialog, Drawer, BottomSheet: giữ focus trong lớp phủ, Esc, trả focus`.

### Task 8: Toast

**Files:** Create `projects/ui/src/lib/toast/toast.ts`, `toast.service.ts`, `toast-region.ts`, `toast.spec.ts`; Modify `public-api.ts`, `projects/{booking-web,cinema-admin,platform-admin}/src/app/app.html`, `app.ts`

**Interfaces:**
- Produces:
  - `ToastComponent`, selector `cb-toast`. Host `role` = `alert` khi tone danger, ngược lại `status`; class `cb-toast cb-toast--{tone}`. Input: `tone: Tone = 'neutral'`, `icon?`, `title?`, `message?`, `action?: string`. Output `actionClick` (bấm nút hành động), `close`. DOM theo `overlay.jsx` `Toast`; icon mặc định `TOAST_ICON` chép nguyên; nút đóng `button.cb-iconbtn[aria-label=Đóng]`.
  - `ToastService` (`providedIn: 'root'`):
    - `toasts: Signal<ToastItem[]>`.
    - `show(t: ToastInput): number` (trả id); `dismiss(id: number): void`.
    - `ToastInput = { tone?: Tone; icon?: IconName; title?: string; message?: string; action?: string; onAction?: () => void; duration?: number }`.
    - `duration` mặc định `4000` (bằng `--duration-toast`); `0` = không tự ẩn.
    - Bấm hành động ⇒ gọi `onAction` rồi ẩn toast.
  - `ToastRegionComponent`, selector `cb-toast-region`, host class `cb-toast-region`, vẽ `toasts()` theo thứ tự thêm vào. Đặt một lần trong `app.html` của cả 3 app.
- [ ] **Step 1: Test đỏ** (`toast.spec.ts`, `vi.useFakeTimers()`):
  - `'tự ẩn sau 4 giây'`: `show({ message: 'Ghế F7 vừa có người khác chọn', tone: 'warning' })` ⇒ region có 1 `.cb-toast.cb-toast--warning`, `role="status"`; tiến 3999 ms vẫn còn; tiến thêm 1 ms ⇒ hết.
  - `'duration 0 thì giữ'`: tiến 60000 ms vẫn còn.
  - `'danger là alert'`: tone `danger` ⇒ `role="alert"`.
  - `'bấm hành động'`: `action: 'Xem'`, `onAction` đếm ⇒ bấm `.cb-toast__action` ⇒ đếm 1, toast biến mất.
  - `'nút đóng'`: bấm `[aria-label=Đóng]` ⇒ toast biến mất.
  - `'nhiều toast xếp theo thứ tự'`: show 3 lần ⇒ 3 toast theo đúng thứ tự.
- [ ] **Step 2:** FAIL. **Step 3:** viết 3 file; thêm `<cb-toast-region />` vào `app.html` + import trong `app.ts` của 3 app. **Step 4:** PASS và `npm test` (spec 3 app vẫn xanh).
- [ ] **Step 5:** Commit `Toast: service + vùng hiển thị, tự ẩn 4 giây`.

### Task 9: BrandScope (và gỡ màu thương hiệu)

**Files:** Create `projects/ui/src/lib/brand/brand-scope.ts`, `brand-scope.spec.ts`; Modify `projects/ui/src/lib/brand/brand.ts`, `brand.spec.ts`, `public-api.ts`

**Interfaces:**
- Consumes: `applyBrand`, `BrandTheme` (bước 1).
- Produces:
  - `clearBrand(el?: HTMLElement): void` trong `brand.ts`: gỡ `--brand`, `--brand-hover`, `--on-brand`, `--brand-soft`, `--brand-ink`, `--focus-ring`, `--seat-mine`, `--on-seat-mine`, `--screen` khỏi `el` (mặc định `<html>`).
  - `themeMode(): BrandTheme` trong `brand.ts`: `data-theme` của `<html>` có chữ `light` ⇒ `'light'`, ngược lại `'dark'`.
  - `BrandScopeDirective`, selector `[cbBrandScope]`. Input `cbBrandScope: string` (màu), `brandMode?: BrandTheme`. Host class `cb-brand-scope`, thuộc tính `data-brand` = màu. Mỗi lần màu hoặc chế độ đổi: `clearBrand(el)` rồi `applyBrand(màu, brandMode ?? themeMode(), el)`. Theo dõi `data-theme` của `<html>` bằng `MutationObserver` (ngắt khi huỷ) để tự đổi khi không truyền `brandMode`.
- [ ] **Step 1: Test đỏ**:
  - `brand.spec.ts` `'clearBrand gỡ hết biến'`: `applyBrand('#2f80ed','dark',el)` rồi `clearBrand(el)` ⇒ `el.getAttribute('style')` rỗng hoặc `null`.
  - `brand-scope.spec.ts` `'áp màu rạp lên khối'`: `<div cbBrandScope="#f2542d" brandMode="dark">` ⇒ `--brand === '#d93b0c'`, class `cb-brand-scope`, `data-brand="#f2542d"`.
  - `'đổi sang màu không hợp lệ thì gỡ màu cũ'`: đổi input thành `'#12'` ⇒ `style.getPropertyValue('--brand') === ''`.
  - `'theo theme của trang'`: `cbBrandScope="#f2542d"`, không truyền `brandMode`, đặt `<html data-theme="light">` ⇒ `--brand-soft === '#ffebe6'`; đổi sang `dark` (chờ MutationObserver: `await fixture.whenStable()` hoặc `await Promise.resolve()`) ⇒ `--brand-soft === '#481c12'`.
- [ ] **Step 2:** FAIL. **Step 3:** viết. **Step 4:** PASS.
- [ ] **Step 5:** Commit `BrandScope + clearBrand: màu rạp theo vùng, đổi theme thì suy lại`.

### Task 10: Trang `/_ds`, kiểm trên trình duyệt, PROGRESS, PR

**Files:**
- Create: `projects/booking-web/src/app/ds/ds.page.ts`, `ds.page.html`, `ds.page.spec.ts`
- Modify: `projects/booking-web/src/app/app.routes.ts`, `PROGRESS.md`

**Interfaces:**
- Consumes: mọi component của Task 1–9 (qua `@cinema/ui`), `ToastService`.
- Produces: route `/_ds` (`loadComponent`) trong booking-web.

- [ ] **Step 1: Test đỏ** (`ds.page.spec.ts`): `'trang /_ds vẽ đủ nhóm'` — render `DsPage` ⇒ có ít nhất 1 phần tử cho mỗi selector: `svg.cb-icon`, `.cb-btn`, `.cb-field`, `.cb-select`, `.cb-switch`, `.cb-tabs`, `.cb-badge`, `.cb-rating`, `.cb-skel`, `.cb-state`, `.cb-dialog`, `.cb-drawer`, `.cb-sheet`, `.cb-toast`, `.cb-brand-scope`.
- [ ] **Step 2:** `npx ng test booking-web --watch=false` ⇒ FAIL.
- [ ] **Step 3: Viết `DsPage`**, bố cục bằng class `cbd-*` có sẵn trong `bundle.css`:
  - Thanh trên có `cb-tabs` "Tối / Sáng", đổi `data-theme` của `<html>`.
  - Mỗi component một mục `cbd-label` + `cbd-row`:
    - Icon: lưới đủ 73 icon kèm tên.
    - Button: 4 biến thể × 4 cỡ, loading, phím tắt, chỉ icon, `a`.
    - Ô nhập: TextField thường / gợi ý / lỗi / disabled / `prefixIcon` / `mono` / textarea; Select.
    - Switch và Tabs.
    - StatusBadge: đủ 16 trạng thái + cỡ lg. AgeRating: 5 loại, `showText`.
    - Skeleton: text, rect, circle, nhiều dòng. EmptyState. ErrorState: 5 kind.
    - Toast: 5 tone tĩnh, cộng nút "Hiện toast" gọi service.
    - Dialog: 5 tone và bản không đóng được, đặt `contained` trong `.cbd-stage` cao 360px; nút mở bản phủ màn hình. Drawer và BottomSheet: tương tự.
    - BrandScope: 2 khối Mây Xanh `#2f80ed` và Hải Đăng `#f2542d`, mỗi khối có nút primary + badge `online`.
  - Thêm route `{ path: '_ds', loadComponent: () => import('./ds/ds.page').then(m => m.DsPage) }`.
- [ ] **Step 4:** `npx ng test booking-web --watch=false` ⇒ PASS.
- [ ] **Step 5: Kiểm bằng Playwright MCP.** Chạy `npm run start:booking` ở nền. Mở `http://localhost:4200/_ds` ở 1440×900 và 390×844, chụp toàn trang ở theme tối rồi sáng (ảnh lưu vào thư mục scratchpad của phiên, không commit). Đánh giá tương phản bằng đoạn sau:

```js
() => {
  const lum = (c) => { const [r, g, b] = c.match(/[\d.]+/g).slice(0, 3).map((v) => { v /= 255; return v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4; }); return 0.2126 * r + 0.7152 * g + 0.0722 * b; };
  const bg = (el) => { for (; el; el = el.parentElement) { const c = getComputedStyle(el).backgroundColor; if (c && !/rgba\(.*, 0\)$/.test(c) && c !== 'transparent') return c; } return getComputedStyle(document.body).backgroundColor; };
  const sel = '.cb-btn__label, .cb-badge, .cb-tab, .cb-field__label, .cb-field__hint, .cb-state__title, .cb-state__desc, .cb-rating, .cb-toast__title, .cb-toast__msg, .cb-switch__label, .cb-dialog__title, .cb-dialog__desc';
  return [...document.querySelectorAll(sel)].filter((el) => !el.closest('[disabled], .cb-field--disabled')).map((el) => {
    const a = lum(getComputedStyle(el).color), b = lum(bg(el)); const r = (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    const s = getComputedStyle(el); const big = parseFloat(s.fontSize) >= 24 || (parseFloat(s.fontSize) >= 18.66 && +s.fontWeight >= 700);
    return { t: el.textContent.trim().slice(0, 30), r: +r.toFixed(2), min: big ? 3 : 4.5 };
  }).filter((x) => x.r < x.min);
}
```
Expected: mảng rỗng ở cả 2 theme. Phần tử nào trượt: ghi vào `PROGRESS.md` (tên, tỉ lệ), không tự sửa màu token.
  - Bàn phím: bấm Tab 15 lần từ đầu trang; mỗi lần `getComputedStyle(document.activeElement)` phải có `boxShadow` hoặc `outlineStyle` khác `none`.
  - Mở Dialog phủ màn hình bằng Enter ⇒ focus nằm trong `.cb-dialog`; Esc ⇒ focus về nút đã mở.
  - Tắt dev server đã chạy.
- [ ] **Step 6:** Tích 4 mục Bước 2 trong `PROGRESS.md`. Dưới mục ghi: quyết định API khác bản React (TextField/Select chiếu ô gốc, `iconOnly`, `showRetry`, ToastService), kết quả tương phản và bàn phím, ảnh đã chụp.
- [ ] **Step 7:** `npm run lint && npm test && npm run test:tz && npm run build` ⇒ tất cả thành công. Commit `Trang /_ds: mọi biến thể component, theme tối/sáng`, push nhánh, mở PR base `main` (mô tả: danh sách component, kết quả kiểm; dòng cuối `🤖 Generated with [Claude Code](https://claude.com/claude-code)`). Xem trạng thái CI một lần. Không merge.

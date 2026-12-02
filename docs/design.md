# UI/UX Design Brief

Project: Invoice and Expense Processing Agent System
Version: 1.0

Style: clean, calm, data-first business application. Light theme only in v1. Plain language, no decorative illustrations, no emojis in the UI.

## 1. Color tokens

Define as CSS variables in `src/styles/tokens.css`. Use variables only; no raw hex values in components.

| Token | Hex | Use |
|---|---|---|
| --color-primary | #0F766E | Primary buttons, links, active nav |
| --color-primary-hover | #115E59 | Hover and pressed |
| --color-primary-soft | #CCFBF1 | Selected row, active nav background |
| --color-accent | #F59E0B | Highlights, low-confidence field border |
| --color-bg | #F8FAFC | App background |
| --color-surface | #FFFFFF | Cards, tables, modals |
| --color-surface-subtle | #F8FAFC | Inset summary tiles and sub-headers |
| --color-border | #E2E8F0 | Dividers, input borders |
| --color-border-strong | #CBD5E1 | Interactive hover and focus borders |
| --color-text | #0F172A | Primary text |
| --color-text-muted | #64748B | Secondary text, helper text |
| --color-success-text | #166534 | Success text |
| --color-success-bg | #DCFCE7 | Success badge background |
| --color-warning-text | #92400E | Warning text |
| --color-warning-bg | #FEF3C7 | Warning badge background |
| --color-danger | #DC2626 | Destructive buttons, errors |
| --color-danger-text | #991B1B | Danger text |
| --color-danger-bg | #FEE2E2 | Danger badge background |
| --color-info-text | #1E40AF | Info text |
| --color-info-bg | #DBEAFE | Info badge background |
| --color-neutral-text | #334155 | Neutral badge text |
| --color-neutral-bg | #E2E8F0 | Neutral badge background |
| --color-focus | #2563EB | Focus ring |

Chart palette (in order): #0F766E, #2563EB, #F59E0B, #7C3AED, #DB2777, #64748B.

## 2. Typography

- Font family: Inter, system-ui, sans-serif. Load Inter from a self-hosted file or the system fallback; no runtime third-party font CDN.
- Monospace (invoice numbers, IDs, trace IDs): "JetBrains Mono", ui-monospace, monospace.
- Amounts and table numbers: `font-variant-numeric: tabular-nums`, right-aligned.

| Style | Size / line height | Weight |
|---|---|---|
| Page title (h1) | 24px / 32px | 600 |
| Section title (h2) | 18px / 28px | 600 |
| Card title (h3) | 16px / 24px | 600 |
| Body | 14px / 20px | 400 |
| Small and helper text | 12px / 16px | 400 |
| Table header | 12px / 16px, uppercase, letter-spacing 0.04em | 600 |
| Stat number | 28px / 36px | 600 |

## 3. Spacing, shape, elevation

- Spacing scale (4px base): 4, 8, 12, 16, 24, 32, 48. Use only these values.
- Page padding: 24px desktop, 16px mobile. Card padding: 16px (24px for large cards).
- Border radius: 8px for inputs and buttons; 10px for cards; 12px for modals; 999px for badges.
- Borders: 1px solid --color-border (`--color-border-strong` on interactive hover).
- Shadows: cards `0 1px 2px rgba(15, 23, 42, 0.04)` (`0 4px 12px rgba(15, 23, 42, 0.06)` hover); dropdowns and modals `0 8px 24px rgba(15, 23, 42, 0.12)`.
- Sidebar width 240px; top bar height 56px; content max width 1280px.
- Breakpoints: 768px (tablet), 1024px (desktop).

## 4. Components

Buttons: height 40px, padding 0 16px, font 14px/500.
- Primary: --color-primary background, white text.
- Secondary: white background, --color-border outline, --color-text.
- Danger: --color-danger background, white text; used for Reject and Delete only.
- Ghost: no border, primary text; for tertiary actions.
- Disabled: 50 percent opacity, no pointer events, tooltip explains why when useful.
- Loading: spinner replaces the label; width stays fixed.

Inputs: height 40px, 1px border, 8px radius, label above (14px/500), helper or error text below (12px). Error state: --color-danger border and message. Required fields marked in the label text, not by color alone.

Tables: white surface, sticky header, 48px row height, hover background #F1F5F9, selected row --color-primary-soft. Numeric columns right-aligned. On mobile, tables scroll horizontally inside their card.

Status badges (pill, 12px/500, padding 2px 10px):

| Status | Text / background |
|---|---|
| PROCESSING | info |
| NEEDS_REVIEW | warning |
| AUTO_APPROVED | success |
| APPROVED | success |
| REJECTED | danger |
| FAILED | danger |
| UPLOADED | neutral |

Severity badges: BLOCKING = danger, WARNING = warning, INFO = info.

Confidence indicator: a number with a small bar. At least 0.90 is success, 0.70 to 0.89 is warning, below 0.70 is danger. Always show the number as well as the color.

Cards: white surface, 1px border, 8px radius. Stat card: label (12px muted), value (28px), optional delta line.

Modals: 12px radius, max width 480px, title, body, footer with Cancel (secondary) on the left of the confirm button. Focus is trapped; Esc closes; confirm is never the default for destructive actions.

Toasts: top right, 4 seconds, success or error, with a close button.

Empty states: centered icon-free text block with a title, one sentence, and one primary action.

Skeletons: #E2E8F0 blocks with a subtle pulse; match the final layout dimensions.

Form validation: validate on blur and on submit; show the first error and move focus to it.

## 5. Layout

- Desktop: fixed sidebar plus scrolling content. Invoice detail uses two columns (file preview 50 percent, form 50 percent).
- Tablet: sidebar collapses to an icon rail.
- Mobile (below 768px): top bar with a menu button; sidebar becomes a drawer; invoice detail stacks (preview above form, collapsible); tables scroll horizontally; buttons in forms become full width.
- Touch targets at least 44px on mobile.

## 6. Accessibility

- Text contrast at least 4.5:1 (all tokens above meet this on their stated backgrounds).
- Visible focus ring: 2px --color-focus with 2px offset on every interactive element.
- Every input has a programmatic label; icon-only buttons have an aria-label.
- Status is never conveyed by color alone (badges include text).
- Keyboard: all flows usable without a mouse; modals trap focus; tables have proper header markup.
- Respect `prefers-reduced-motion` (disable pulse and transitions).

## 7. Content style

- Sentence case for buttons and headings. Verbs for actions: Upload invoices, Approve, Reject.
- Currency shown with the invoice's currency code and two decimals; dates as `DD MMM YYYY`.
- Error messages say what happened and what to do next, without technical detail.

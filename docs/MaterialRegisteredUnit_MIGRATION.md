# MaterialRegisteredUnit Migration Notes

## Overview

`MaterialRegisteredUnit` (`src/components/control/MaterialRegisteredUnit.tsx`) is the
React/TypeScript port of the legacy `MaterialRegisteredUnit.js` + `SubSelectUnion.js` Vue 2
compound component. It renders the material-SKU selection row (SKU selector, SKU name,
unit dropdown, amount, package standard) used in all document item edit panels and pages.


## Current working label flow (2026-12-01)

1. Importing `MaterialStockKeepUnitManager` registers SKU, item, material, and foundation resources. `getI18nRootConfig()` returns the typed namespace/prefix/fallback descriptor.
2. The constructor translates its label template with `ServiceUtilityHelper.resolveI18nKey`, then merges `props.labelObject`. Caller wording and deliberate empty captions take precedence.
3. Field-meta methods supply translated `labelValue`. `useSubSelectUnion` assembles fields and merges `includedFieldMetaList`; it does not translate captions.
4. The wrapper passes the final fields and `controller.labelObject` to `AsyncField`, which calls `ServiceUtilityHelper.resolveFieldMetaLabels(fields, { labelObject })`.
5. The method fills `fieldLabel` for main and inline `postFieldMeta` fields. `InputFieldUnion` forwards that text to the input's ProForm label.

Normal page controllers call the same list method with `{ i18nConfig }`. The hardcoded namespace tables and `buildI18nLabelObject` helper were removed. Correct constructor text alone is insufficient until it reaches `fieldLabel`; the earlier renderer omitted that handoff.

Quantity wording remains caller-specific and controls amount visibility. Unit captions can use a matching label-map entry or explicit metadata key. Selected option text follows the backend data path separately.

See [the current i18n page flow](NEW_UI_I18N_PAGE_FLOW.md#14-special-case--sub-selection-i18n-regression) for precedence and resource ownership. The user confirmed the runtime fix; 23 focused tests passed, including rendered material/warehouse controls and page-controller delegation.

The selection notes below preserve earlier migration sessions. Current cascade assembly, override merging, and updates are owned by `useSubSelectUnion`.

---

## Architecture

### Class hierarchy (legacy → new)

```
Legacy:                              New:
SubSelectUnion.js (mixin)            MaterialRegisteredUnitController (class)
  └── MaterialRegisteredUnit.js          (owns all business logic)
        └── Vue.extend({...})        MaterialRegisteredUnit (React FC)
                                         (renders via AsyncField)
```

### File mapping

| New file | Legacy source |
|---|---|
| `src/components/control/MaterialRegisteredUnit.tsx` | `admin/js/component/template/MaterialRegisteredUnit.js` + `admin/js/component/template/SubSelectUnion.js` |

---

## Key Changes Made During Migration Sessions

### 1. Disable flag: string method name resolution

**Problem:** `disabledFlag: 'disableNotInInit'` was treated as a truthy string and the
material selector was always disabled.

**Root cause:** `checkDisableFlag` passed the raw string value through to sub-components
without resolving it. In the legacy stack, `equalsTrueByVueMethod` resolved method names
on the Vue component instance at render time. In React that layer does not exist.

**Fix:** Added `resolveDisableField(field, parentController)`:
- `true` → disabled
- `false` / `'false'` / empty → not disabled
- string → looked up as a method on `pageMeta.parentController`, called, result used
- method not found → treated as disabled (safe default)

**Files changed:**
- `MaterialRegisteredUnit.tsx` — added `resolveDisableField`, updated `checkDisableFlag`
  to accept and pass `parentController`; added `parentController` getter on
  `MaterialRegisteredUnitController`

### 2. `disableNotInInit` method on `DocItemEditController`

**Problem:** `resolveDisableField` looked up `'disableNotInInit'` on `pageMeta.parentController`
(the item edit controller), but the method didn't exist.

**Fix:** Added `disableNotInInit()` to `DocItemEditController`:
- Returns `false` in NEW mode (new items are always editable)
- In EDIT mode: returns `true` when `itemStatus` is not INITIAL (1) or REJECTED (5)

Mirrors `ServiceEditorControlHelper.defControlMinxin.disableNotInInit` in legacy JS.

**Files changed:**
- `src/controllers/DocItemEditController.ts` — added `disableNotInInit()` method
- `src/constants/docStatus.ts` — added `REJECTED: 5` constant

### 3. Material auto-fill on selection

**Problem:** Selecting a material SKU did not auto-populate `refMaterialSKUId`,
`refMaterialSKUName`, `packageStandard`, `unitPrice`, or reload the unit dropdown.

**Root cause (select handler not firing):** The `refMaterialSKUUUID` field `settings` had
`postLoadHandleModule` but no `handler`, `postLoadUrl`, or `keyField`. `SelectField`'s
`buildInitSelectHandler` bails out when none of those three are present, resulting in
`selectHandler = undefined` and `onChange = undefined`. Nothing fired on selection.

**Fix:** Changed `getFieldMetaConfig` to accept `onMaterialSelected: (uuid: string) => void`
and wire it as `settings.handler` (via a legacy-compatible `e.params.data.id` adapter).
`SelectField` → `buildInitSelectHandler` picks up the explicit `handler` and calls it on
every selection.

**Root cause (value changes not reflected in ProForm):** `MaterialRegisteredUnit` is
rendered via `RefControl`, which does not pass `fnValueChange`. Even if the handler fired,
`fnValueChange?.()` was a no-op.

**Fix:** `handleMaterialChange` in the React component now:
1. Resolves `formRef` from `pageMeta.parentController.formRef`
2. Resolves `uiModelSubPath` from `pageMeta.parentController.getUIModelSubPath()`
3. Calls `formRef.current.setFieldsValue({ [uiModelSubPath]: patch })` so ProForm
   sees the new values and re-renders the form fields

Also fixed `EditPanel.tsx` to wire `controller.formRef = formRef` (same pattern as
`DocumentEditPage.tsx`) so the formRef is reachable from within the panel.

**Fields auto-populated on material selection:**
| SKU model field | Form field |
|---|---|
| `id` | `refMaterialSKUId` |
| `name` | `refMaterialSKUName` |
| `uuid` | `refMaterialTemplateUUID` |
| `packageStandard` | `packageStandard` |
| `purchasePrice` | `unitPrice` |
| `purchasePriceDisplay` | `unitPriceDisplay` |

Unit dropdown (`refUnitUUID`, `refUnitUUID2`, `refUnitUUID3`, `refUnitUUID4`) is reloaded
from `materialStockKeepUnit/loadMaterialSKUUnitListService` with `baseUUID` = the selected
SKU's UUID (via `getSubModuleUpdatedKeyValue` which handles the registered-product case
where `refMaterialSKUUUID !== uuid`).

**Files changed:**
- `MaterialRegisteredUnit.tsx` — reworked `getFieldMetaConfig` (handler wiring),
  reworked `handleMaterialChange` (formRef + subPath aware patch)
- `src/components/page/EditPanel.tsx` — added `controller.formRef = formRef` wiring

---

## API calls made by `handleMaterialChange`

```
GET  materialStockKeepUnit/loadModuleEditService?uuid=<selectedUUID>
POST materialStockKeepUnit/loadMaterialSKUUnitListService  { baseUUID: <skuUUID> }
```

---

## Known limitations / TODOs

- `postLoadHandleModule` parameter renamed to `onMaterialSelected` in `getFieldMetaConfig` —
  any caller that passed a `postLoadHandleModule`-style callback (full uiModel) needs to be
  aware it now receives only the UUID.
- `refMaterialSKUUUID` field still does NOT auto-populate when editing an existing item
  that already has a value (the unit dropdown rebuilds correctly via `getInitSubSelectConfig`
  on first render, but the SKU text fields are read-only so no re-population is needed).
- Registered-product flow (`serialId`-based selection via `refMaterialTemplateUUID`) is not
  yet wired — `setToBaseModule` stub exists but is not called from any React event path.

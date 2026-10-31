# MaterialRegisteredUnit / MaterialSKU Control — Migration Notes

## Overview

`MaterialRegisteredUnit` is the primary widget for selecting a material SKU on item-level
edit pages (PurchaseRequest, Inquiry, InboundDelivery, etc.).  The legacy implementation
was a Vue 2 component in `admin/js/component/template/MaterialRegisteredUnit.js`; the new
implementation lives in `src/components/control/MaterialRegisteredUnit.tsx`.

---

## 1. Component Architecture

### Legacy (Vue 2)

```
MaterialRegisteredUnit.js
  ├── data()  → dataContent (local form state)
  ├── props   → disabledFlag, disableMaterial, disableAmount[2-4], disableOtherAttr,
  │             refUnitUid, fnValueChange, pageMeta
  ├── computed: disableOtherAttrFlag, comDisableMaterial, comDisableAmount[2-4]
  ├── methods: disabledMaterialAttributesCore, getSubModuleUpdatedKeyValue,
  │            fnSetBaseModule, getInitBaseSelectConfig, getFieldMetaConfig
  └── static:  standardEditFieldMeta
```

### New (React + TypeScript)

```
MaterialRegisteredUnit.tsx
  ├── MaterialRegisteredUnitController  (class — all legacy business logic)
  │     ├── disableOtherAttrFlag         (getter — was Vue computed)
  │     ├── comDisableMaterial/Amount[N] (getters)
  │     ├── disabledMaterialAttributesCore()
  │     ├── getSubModuleUpdatedKeyValue()
  │     ├── getInitBaseSelectConfig()    (returns fieldList + select settings)
  │     └── getFieldMetaConfig()        (assembles FieldMeta array for AsyncField)
  ├── MaterialRegisteredUnit            (React FC — renders via AsyncField)
  └── MaterialRegisteredUnitStandardFieldMeta  (exported constant for use in paras)
```

---

## 2. Disable Flag Resolution

### Problem

Legacy `MaterialRegisteredUnit.js` declared fields with `disableMaterial: 'disableNotInInit'`
(a string).  The string was passed down through `SubSelectUnion` → `InputField` where
`AsyncPage.equalsTrueByVueMethod({ value, parentVue })` resolved the string as a Vue method
name on the parent controller.

The new stack had no such resolution layer — any non-empty string was treated as `true`
(always disabled).

### Fix

`resolveDisableField()` in `MaterialRegisteredUnit.tsx`:

```ts
function resolveDisableField(
    field: boolean | string | undefined,
    parentController: Record<string, unknown> | undefined,
): boolean | undefined {
    if (field === true) return true;
    if (field === false || field === 'false' || !field) return undefined;
    if (typeof field === 'string') {
        const fn = parentController?.[field];
        if (typeof fn === 'function') {
            return !!(fn as () => unknown).call(parentController);
        }
        return true;  // method not found → disabled to be safe
    }
    return undefined;
}
```

`parentController` comes from `pageMeta.parentController` (set by `ServiceEditController.buildAsyncPageMeta()` as `this`).

### disableNotInInit — new method on DocItemEditController

`DocItemEditController.disableNotInInit()` mirrors the legacy `ServiceEditorControlHelper.defControlMinxin.disableNotInInit`:

```ts
disableNotInInit(): boolean {
    if (this.processMode !== PROCESSMODE_EDIT) return false;  // NEW mode: always editable
    const status = this.getStatus();
    if (status === undefined) return false;
    return status !== DOC_STATUS.INITIAL && status !== DOC_STATUS.REJECTED;
}
```

- **NEW mode**: always returns `false` (editable) — the Add button only appears when the parent is INITIAL.
- **EDIT mode**: disabled when item status is not INITIAL (1) or REJECTED (5).
- `DOC_STATUS.REJECTED = 5` — maps to legacy `REJECT_APPROVAL = 5`.

---

## 3. Auto-fill on Material Selection

### Legacy flow

When the user selected a material SKU from the popup select:

1. `Select2.onChange` → `handleMaterialUUIDChange(uuid)` on `MaterialRegisteredUnit`
2. Called `fnSetBaseModule({ baseModuleType, baseModuleUUID })` on `SubSelectUnion`
3. `SubSelectUnion.fnSetBaseModule` → `ServiceHttpRequestHelper.buildInitSelectHandler`
4. `buildInitSelectHandler` fetched `materialStockKeepUnit/loadModuleEditService?uuid=...`
5. Applied `fieldList` via `ServiceUtilityHelper.setSelect2ModelValue`:

```js
fieldList = [
    'packageStandard',
    { sourceField: 'id',                targetField: 'refMaterialSKUId' },
    { sourceField: 'uuid',              targetField: 'refMaterialTemplateUUID' },
    { sourceField: 'purchasePrice',     targetField: 'unitPrice' },
    { sourceField: 'purchasePriceDisplay', targetField: 'unitPriceDisplay' },
]
```

`refMaterialSKUName` was not in `fieldList` — Select2 set it automatically from the option label text.

6. After applying fieldList, called `updateSubFieldIns` which updated unit sub-selects:
   `requestData.baseUUID = getSubModuleUpdatedKeyValue(loadedModel)`

### New flow (`handleMaterialChange` in MaterialRegisteredUnit.tsx)

```ts
const handleMaterialChange = useCallback(async (uuid: string) => {
    // Resolve formRef and sub-path for setFieldsValue
    const parentCtrl = pageMeta?.parentController as any;
    const formRefCurrent = parentCtrl?.formRef?.current;
    const uiModelSubPath = typeof parentCtrl?.getUIModelSubPath === 'function'
        ? parentCtrl.getUIModelSubPath()
        : undefined;

    const applyPatch = (patch: Record<string, unknown>) => {
        if (fnValueChange) fnValueChange(patch);
        if (formRefCurrent) {
            const formPatch = uiModelSubPath ? { [uiModelSubPath]: patch } : patch;
            formRefCurrent.setFieldsValue(formPatch);
        }
    };

    if (!uuid) {
        applyPatch({ refMaterialTemplateUUID: '', refMaterialSKUUUID: '', refMaterialSKUId: '', refMaterialSKUName: '' });
        // clear unit dropdowns ...
        return;
    }

    const model = await apiGet('materialStockKeepUnit/loadModuleEditService', { uuid });
    const sku = model.materialStockKeepUnitUIModel ?? model;

    applyPatch({
        packageStandard:       sku.packageStandard ?? '',
        refMaterialSKUId:      sku.id ?? '',
        refMaterialSKUName:    sku.name ?? '',          // ← not in legacy fieldList, set from SKU name
        refMaterialTemplateUUID: sku.uuid ?? '',
        unitPrice:             sku.purchasePrice ?? '',
        unitPriceDisplay:      sku.purchasePriceDisplay ?? '',
    });

    // Reload unit sub-selects
    const subUuid = controller.getSubModuleUpdatedKeyValue(sku);
    asyncFieldRef.current?.updateConfig({ fieldName: 'refUnitUUID', settings: { ... baseUUID: subUuid } });
    // ... refUnitUUID2/3/4 same
}, [fnValueChange, props, effectiveLabelObject, pageMeta]);
```

### Key design decisions

| Legacy | New |
|---|---|
| `vm.$set(parentContent, field, val)` | `formRef.current.setFieldsValue({ [subPath]: patch })` |
| `fnValueChange` called by SubSelectUnion | `fnValueChange` kept as optional; new code calls it too |
| `refMaterialSKUName` from Select2 label | Taken from `sku.name` in the API response |
| `subPath` implicit in Vue parent chain | Resolved via `parentController.getUIModelSubPath()` |

### Why `fnValueChange` was never triggered before

`RefControl` renders `MaterialRegisteredUnit` directly without passing `fnValueChange`.
The `fnValueChange` prop was only wired if the consumer explicitly set it in `paras`.
Since no existing controller sets it, it was always `undefined` — the form never received
auto-fill values.

The fix reads `formRef` directly from `pageMeta.parentController` (the `ServiceEditController`
instance), which is always available.  `fnValueChange` is now a fallback supplement, not
the primary channel.

---

## 4. Unit Sub-select Refresh

After material selection, the unit dropdowns (`refUnitUUID`, `refUnitUUID2/3/4`) must
reload from `materialStockKeepUnit/loadMaterialSKUUnitListService` with the new `baseUUID`.

The `baseUUID` is resolved by `getSubModuleUpdatedKeyValue(sku)`:
- **Standard material** (no registeredProductUUID on the SKU): returns `sku.uuid`
- **Registered-product material** (has `refMaterialSKUUUID`): returns `sku.refMaterialSKUUUID`

The update is pushed via `asyncFieldRef.current.updateConfig({ fieldName, settings })` which
calls down to each `SelectField` so it re-fetches its option list.

---

## 5. File Locations

| File | Purpose |
|---|---|
| `src/components/control/MaterialRegisteredUnit.tsx` | Full implementation |
| `src/controllers/DocItemEditController.ts` | `disableNotInInit()` method |
| `src/constants/docStatus.ts` | `DOC_STATUS.REJECTED = 5` added |
| `src/components/control/RefControl.tsx` | Renders `MaterialRegisteredUnit` via `pageMeta` passthrough |

---

## 6. Usage Example (PurchaseRequestMaterialItemController)

```ts
{
    fieldName: RefControlIds.MaterialRegisteredUnit,
    refControl: {
        id: RefControlIds.MaterialRegisteredUnit,
        paras: {
            ref: 'materialUnit',
            disabledFlag: 'disableNotInInit',   // resolved via parentController method
            includedFieldMetaList: [MaterialRegisteredUnitStandardFieldMeta],
        },
    },
    inputClass: 'col-md-10',
}
```

`disabledFlag: 'disableNotInInit'` is resolved by `resolveDisableField` → looks up
`parentController.disableNotInInit` → calls it → returns `false` when status is
INITIAL or REJECTED, `true` otherwise.

---

## 7. Material Dropdown Empty List Fix (2026-10-29)

### Problem

The material SKU dropdown showed `"undefined-undefined"` for every option.

### Root Cause (two steps)

**Step 1 — listSubPath wrong:** `listSubPath: 'materialStockKeepUnitUIModel'` was added
assuming the standard `searchModuleWrapper` response format. But `searchLeanModuleListService`
passes `convertDataList = null`, so `genDefOKJSONArray` serializes the raw `ServiceEntityNode`
list **directly** — no UIModel wrapper:

```json
{ "errorCode": "OK", "content": [ { "uuid": "...", "id": "SKU001", "name": "Material A" }, ... ] }
```

With `listSubPath` set, `formatSelectResult` did `rawUnit = rawUnit['materialStockKeepUnitUIModel']`
which returned `undefined`, so every `fetchObjValueByPath(undefined, 'id')` call returned `undefined`.

**Step 2 — wrong textField:** The original code had `textField: 'name'` but the legacy
Select2 used `'id-name'` (compound). Both issues were addressed in the same fix below.

### Fix

Removed `listSubPath` and kept `textField: 'id-name'`:

```ts
settings: {
    getMetaDataUrl: 'materialStockKeepUnit/searchLeanModuleListService',
    method: 'post',
    requestData: {},
    idField: 'uuid',
    textField: 'id-name',   // compound: "SKU001-Material A" — no listSubPath needed
    handler: materialSelectHandler,
},
```

### Key Rule

`listSubPath` is only needed when `searchModuleWrapper` is called with a non-null
`convertDataList` (e.g. `getServiceModuleListCore`) — those endpoints wrap each item under
`<modelName>UIModel`. When `convertDataList = null` (lean/search endpoints), objects are
serialized flat and `listSubPath` must be omitted.

---

## 8. Material SKU Modal Picker (2026-10-29)

### Root Cause — dropdown was wrong from the start

Investigation of the legacy `MaterialRegisteredUnit.js` revealed that `refMaterialSKUUUID`
was **never** a dropdown select. Legacy config:

```js
fieldType: AbsInput.FIELDTYPE.Select2       // Select2 widget
popupConfigure.postActionMethod: vm.searchBaseBySelector
```

No `getMetaDataUrl` / `idField` / `textField` on the field — the Select2 option list was
**never populated from a server list**. Instead:

- User clicks the search icon
- `searchBaseBySelector()` → `initSelectModal()` → opens `MaterialSkuSelect` modal
- Modal backed by `materialStockKeepUnit/searchTableService`
- After row click → `setToBaseModule({ materialStockKeepUnitUIModel: { uuid } })` →
  `handleMaterialChange(uuid)` fills all sibling fields

`searchLeanModuleListService` was called only to **pre-populate a single-item Select2**
after selection — never to populate a dropdown list.

### Fix — `MaterialSKUPickerField` component

The `refMaterialSKUUUID` entry was removed entirely from `getFieldMetaConfig`'s field list.
In its place, a new `MaterialSKUPickerField` component renders inside `MaterialRegisteredUnit`:

```
[Label]  [readonly Input: "SKU-ID - SKU-Name"]  [🔍 Button]
                              ↓ click
            Ant Design Modal
            ┌─────────────────────────────────────────┐
            │  [ID filter]  [Name filter]  [Search]   │
            │                                         │
            │  Table (paged, searchTableService):      │
            │  id | name | material type | package std │
            │  ← click row to select →                │
            └─────────────────────────────────────────┘
```

- **Trigger**: read-only `Input` showing current `refMaterialSKUId - refMaterialSKUName`
- **Search**: sends POST to `/api/materialStockKeepUnit/searchTableService` with DataTables
  protocol `{ draw, start, length, content: { id, name } }`
- **Response**: `{ data: [ { materialStockKeepUnitUIModel: {...} | flat row }, ... ], recordsTotal }`
- **Row click**: calls `handleMaterialChange(uuid)` which fetches full SKU details and
  runs `applyPatch(...)` to populate all sibling fields via ProForm `setFieldsValue`

### `getFieldMetaConfig` signature change

`onMaterialSelected` callback parameter removed (it was wired to the old dropdown
`handler` setting, which is no longer needed). The picker component receives
`handleMaterialChange` directly via the FC closure.

```ts
// Before:
getFieldMetaConfig(onMaterialSelected?: (uuid: string) => void): { fieldMetaList }

// After:
getFieldMetaConfig(): { fieldMetaList }
```

### Module-level `_skuDrawCounter`

`MaterialRegisteredUnit.tsx` declares its own `let _skuDrawCounter = 0` (module-scoped) used
by `MaterialSKUModal` to set the DataTables `draw` counter on each request. This is
separate from `ServiceManager.ts`'s `_drawCounter`.

---

## 9. Final Architecture — fieldMeta-only pattern (2026-10-29)

### User feedback

> "Why do you need to write HTML code in MaterialUnit? We only define sectionMeta and fieldMeta in our Control."

The previous `MaterialSKUPickerField` component (inline HTML: Input + Button + Modal) was
wrong. The correct pattern: `MaterialRegisteredUnit` only defines `fieldMeta`. The rendering
infrastructure (`SelectField.tsx`) handles the search button automatically from
`popupConfigure.postActionMethod`.

### Final approach

1. **`refMaterialSKUUUID` in `getFieldMetaConfig`** — standard `fieldType: 'select'` entry with:
   ```ts
   {
       fieldName: 'refMaterialSKUUUID',
       hiddenDisplay: vm.hiddenDisplaySelectMaterial(),
       labelValue: vm.labelObject.refMaterialSKUId,
       fieldType: 'select',
       disabled: vm.comDisableMaterial,
       updatePrice: { fieldName: AsyncFieldUpdatePriceField.refMaterialSKUUUID },
       popupConfigure: {
           postActionMethod: () => vm.searchBaseBySelector(),
       },
   }
   ```

2. **`searchBaseBySelector()` on `MaterialRegisteredUnitController`** — adapter method:
   ```ts
   searchBaseBySelector(): void {
       this.props.onOpenSKUSelector?.();
   }
   ```

3. **`MaterialRegisteredUnitProps.onOpenSKUSelector`** — optional adapter hook. FC wires it
   to `setSkuModalOpen(true)`.

4. **`MaterialSKUModal`** — standalone modal component (no inline field row). FC renders
   `<MaterialSKUModal open={skuModalOpen} onClose={...} onSelect={handleMaterialChange} />`.

5. **`SelectField.tsx`** reads `fieldMeta.popupConfigure.postActionMethod` and renders
   `Space.Compact` + `Button(SearchOutlined)` when set — the search button appears automatically
   next to the ProFormSelect without any custom HTML in `MaterialRegisteredUnit`.

### Flow
```
User clicks search button (rendered by SelectField)
    → postActionMethod() → searchBaseBySelector() → onOpenSKUSelector() → setSkuModalOpen(true)
    → MaterialSKUModal opens → user picks row → onSelect(uuid)
    → handleMaterialChange(uuid) → fetchLoadModuleEditService → applyPatch(fieldValues)
```


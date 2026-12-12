# Field-Copy-After-Selection Mechanisms: Legacy vs New UI

Analysis of all patterns that copy fields from a selected item into a form/model after a selection event.

---

## Legacy UI: 7 Distinct Mechanisms

### Mechanism 1 — `initSelectConfig` + `setSelect2ModelValue` (centralized standard)

**File:** `ServiceHttpRequestHelper.js` ~line 2096  
**Trigger:** `select2:select` or `typeahead:selected` jQuery event  
**Source:** Backend HTTP response (`uiModel`)  
**Target:** `parentContent` via `vm.$set`  
**Uses fieldList:** Yes — `String | {sourceField, targetField}`

The "official" centralized path. Call chain:
1. `initSelectConfig` registers the jQuery event
2. `genDefSelect2SelectHandler` (line 2905) handles the event, fires backend request if `postLoadUrl` set
3. `setSelect2ModelValue` (line 2999) iterates `fieldList`, calling `setSelect2FieldValue` for each entry
4. `setSelect2FieldValue` (line 3047) resolves source/target field names and calls `setFieldValueWrapper` → `vm.$set`

`initSelectConfigBatch` (line 2064) is a convenience wrapper that loops over an array of config objects and calls `initSelectConfig` for each — rarely used outside the helper itself.

---

### Mechanism 2a — `Select2Field.initSelectConfigure` (declarative component path)

**File:** `AsyncControlElement.js` line 593  
**Trigger:** Vue `mounted` lifecycle; calls `initSelectConfig` internally  
**Source:** Backend HTTP response  
**Target:** `vm.parentContent` prop  
**Uses fieldList:** Yes — declared in `fieldMeta.settings.fieldList` in page meta config

The newer preferred approach. `fieldList` is configuration data declared in the page/section meta object; the component wires the event automatically on mount with no explicit `initSelectConfig` call in the controller.

Example usages (fieldList in settings):
- `OrganizationControl.js` line 168: `fieldList: [{sourceField:'name', targetField:'parentOrganizationName'}]`
- `SystemExecutorSettingEditor.js` line 166: `fieldList: [{sourceField:'name', targetField:'refExecutorName'}, ...]`
- `StandardMaterialUnitControl.js` line 160: `fieldList: [{sourceField:'name', targetField:'refMaterialUnitName'}]`

---

### Mechanism 2b — `ModalSelect2Field.setToValue` (modal table selector)

**File:** `AsyncControlElement.js` line 1091  
**Trigger:** Vue `selectResult` event when user confirms a modal table selection  
**Source:** Selected row object from DataTable (not a backend response)  
**Target:** `vm.parentContent` via `setSelect2ModelValue`  
**Uses fieldList:** Yes — `settings.fieldList`, same `String | {sourceField, targetField}` shape

Same fieldList contract as Mechanism 1, but the source is the selected table row, not an HTTP response. Used when selection is done through a popup search/browse modal rather than a dropdown.

---

### Mechanism 3 — `SubSelectUnion` + `fnSetModel` (cascading sub-selects)

**File:** `SubSelectUnion.js` lines 706, 924  
**Trigger:** Base selection triggers sub-select reload; `fnSetModel` is mapped to `postLoadHandleModule`  
**Source:** Backend HTTP response  
**Target:** `vm.content` via `setValueToFieldMeta`  
**Uses fieldList:** Yes — declared in `getInitBaseSelectConfig()` / `getInitSubSelectConfig()` of each subclass

Specifically for dependent/cascaded selects. `fieldList` handles standard field copies; `fnSetModel` callback handles custom writes beyond what `fieldList` covers.

Concrete subclasses using this mechanism:

| Component | Base fieldList | Sub fieldList |
|---|---|---|
| `CustomerContactUnion` | `[{id→partyId}, {uuid→refUUID}, 'telephone', 'address', ...]` | `[{id→contactId}, {name→contactName}, {mobile→contactMobile}]` |
| `WarehouseAndAreaUnion` | `[{id→comWarehouseIdField}]` + `fnSetWarehouse` | `[{name→comWarehouseAreaNameField}]` + `fnSetWarehouseArea` |
| `MaterialRegisteredUnit` | `['packageStandard', {id→refMaterialSKUId}, {uuid→refMaterialTemplateUUID}, {purchasePrice→unitPrice}, ...]` | — |

---

### Mechanism 4 — Legacy direct `select2:close` + `vm.$set` (~107 files)

**Trigger:** `select2:close` jQuery event, inline handler per screen  
**Source:** `$(elem).val()`, optionally a backend `$http.get`  
**Target:** Hardcoded `vm.content.*` or `vm.cache.*` paths  
**Uses fieldList:** No — hardcoded field names

Oldest pattern, predates `initSelectConfig`. Widespread across all modules. Two sub-patterns:

**Pattern A — Simple single-field assignment (enum selects, search filters):**
```js
$(vm.eleVocationType).on("select2:close", function (e) {
    vm.$set(vm.cache.calendarTemplateItem, 'vocationType', $(vm.eleVocationType).val());
});
```

**Pattern B — select2:close + backend HTTP load + multiple `vm.$set` writes:**
```js
$(vm.eleRefCostCenterUUID).on("select2:close", function (e) {
    vm.$set(vm.content.prodWorkCenterUIModel, 'refCostCenterUUID', $(vm.eleRefCostCenterUUID).val());
    vm.$http.get(url).then(function (response) {
        vm.$set(vm.content.prodWorkCenterUIModel, 'refCostCenterName', content.name);
        vm.$set(vm.content.prodWorkCenterUIModel, 'refCostCenterId', content.id);
    });
});
```

---

### Mechanism 5 — Domain manager callbacks (`WarehouseManager`, `MaterialStockKeepUnitManager`)

**Files:** `WarehouseManager.js` line 448, `MaterialStockKeepUnitManager.js` line 982  
**Trigger:** `select2:select` via `initSelectConfig handler`, or direct `select2:close`  
**Source:** DOM value + optional `$.ajax` backend load  
**Target:** Caller-provided callbacks: `fnSetWarehouseUUID`, `fnSetWarehouse`, `fnSetMaterialSKU`, etc.  
**Uses fieldList:** No — callback delegation; caller decides what fields to assign

Centralized at the domain-utility level but imperative rather than data-driven. The caller receives the full selected model and assigns fields explicitly.

---

### Mechanism 6 — `SrcSelectInputUnion.fnSrcDocumentSelected`

**File:** `SrcSelectInputUnion.js` line 377  
**Trigger:** `postLoadHandleModule` callback after backend load  
**Source:** Full backend response at `vm.meta.srcDocPath`  
**Target:** `vm.cache.srcDocument` via `vm.$set` + Vue `$emit srcDocSelect`  
**Uses fieldList:** No — writes the whole document to a cache object, emits event for parent

Different contract entirely — instead of mapping individual fields, it stores the whole source document model in cache and raises an event. Consumers receive the whole model and decide what to read.

---

### Mechanism 7 — `ServiceModelPopupEditor._genInitSelectField` + `postUpdateFields`

**File:** `ServiceModelPopupEditor.js` line 230  
**Trigger:** `select2:close`  
**Source:** `vm.cache.data[sourceField]` — **local cache**, not a backend response  
**Target:** `vm.cache.data[targetField]` via `vm.$set`  
**Uses fieldList:** Yes — `editField.postUpdateFields`, same `{sourceField, targetField}` shape

Same fieldList shape as Mechanism 1, but data flow is different: source and target are both within the same local cache object. No HTTP request involved.

---

## Comparison Table

| # | Mechanism | Trigger | Source | Target | fieldList shape |
|---|---|---|---|---|---|
| 1 | `initSelectConfig` / `setSelect2ModelValue` | `select2:select` / `typeahead:selected` | Backend HTTP response | `parentContent` | `String \| {sourceField, targetField}` |
| 2a | `Select2Field.initSelectConfigure` | Vue `mounted` (declarative) | Backend HTTP response | `vm.parentContent` prop | Same — in `settings.fieldList` |
| 2b | `ModalSelect2Field.setToValue` | Vue `selectResult` event (modal confirm) | Selected table row | `vm.parentContent` | Same |
| 3 | `SubSelectUnion` + `fnSetModel` | Cascading sub-field update | Backend HTTP response | `vm.content` | Same — in `getInitBaseSelectConfig()` |
| 4 | Direct `select2:close` + `vm.$set` | `select2:close` inline handler | DOM val + optional `$http.get` | Hardcoded `vm.content.*` | None — hardcoded |
| 5 | Domain manager callbacks | `select2:select` / `select2:close` | DOM val + optional `$.ajax` | Callback `fnSetXxx` | None — callback delegation |
| 6 | `SrcSelectInputUnion.fnSrcDocumentSelected` | `postLoadHandleModule` after backend load | Full backend response sub-path | `vm.cache.srcDocument` + `$emit` | None — whole-model write |
| 7 | `ServiceModelPopupEditor` + `postUpdateFields` | `select2:close` | `vm.cache.data[sourceField]` (local) | `vm.cache.data[targetField]` | `{sourceField, targetField}` |

**Key distinction:** Mechanisms 1–3 and 7 use `fieldList` (generic, data-driven); Mechanisms 4–6 use hardcoded field names or callback delegation (imperative, screen-specific).

---

## New UI Coverage

| Legacy mechanism | New UI equivalent | Status |
|---|---|---|
| 1. `initSelectConfig` / `setSelect2ModelValue` | `ServiceUtilityHelper.ts` — full TypeScript port; jQuery DOM binding replaced by `buildInitSelectHandler` for React `onChange` | Ported |
| 2a. `Select2Field.initSelectConfigure` | `SelectField.tsx` via `buildInitSelectHandler` | Ported |
| 2b. `ModalSelect2Field.setToValue` | `ModalSelectField.tsx` line 77 — `fieldList` wiring has `console.warn` stub | **Partial (TODO)** |
| 3. `SubSelectUnion` + `fnSetModel` | `useSubSelectUnion.ts` + `applyFieldList` (lines 122–135) | Ported |
| 4. Direct `select2:close` + `vm.$set` | Per-component `onChange` handlers in React | By design — no centralization needed |
| 5. Domain manager callbacks | Not yet encountered in migrated components | Pending |
| 6. `SrcSelectInputUnion.fnSrcDocumentSelected` | `SrcSelectInputUnion.ts` (partial port in progress) | In progress |
| 7. `ServiceModelPopupEditor` + `postUpdateFields` | Not migrated | Pending |

### Gap to watch
`ModalSelectField.tsx:77` has a `console.warn('ModalSelectField: setSelect2ModelValue fieldList wiring needed')` — the `fieldList` copy path for modal table selectors is not yet implemented in the new UI.

---

## New UI: `fieldList` Call Stack (Mechanism 3 — `useSubSelectUnion`)

Traced from `MaterialRegisteredUnit.tsx` `getInitBaseSelectConfig()` fieldList through to the final value write.

### How `postLoadHandleModule` gets wired

`handleBaseChange` is not wired at render time. It is injected dynamically when `postUpdate()` is called (after page data loads):

```
postUpdate()                                       useSubSelectUnion.ts:280
  asyncFieldRef.current?.updateConfig({
      fieldName: 'refMaterialSKUUUID',
      settings: {
          postLoadHandleModule: handleBaseChange,  ← wired here
          initValue: currentUuid,
          ...
      }
  })
```

### Full call stack after user selects a base item

```
User selects a base item in the SelectField dropdown
│
▼
SelectField fires settings.postLoadHandleModule(uuid)
  │  (wired to handleBaseChange by postUpdate() above)
  │
▼
handleBaseChange(uuid)                             useSubSelectUnion.ts:204
  │
  ├─ 1. applyPatch({ [getBaseKeyFieldName()]: uuid })
  │       writes 'refMaterialSKUUUID' into content immediately
  │
  ├─ 2. apiGet(baseApiConfig.postLoadUrl, { uuid })
  │       → GET materialStockKeepUnit/loadModuleEditService?uuid=...
  │       returns raw response object
  │
  ├─ 3. Unwrap model                              useSubSelectUnion.ts:239-245
  │       scan response values for the object whose .uuid === uuid
  │       → baseModel = materialStockKeepUnitUIModel { ... }
  │
  ├─ 4. applyFieldList(baseModel, baseApiConfig.fieldList, fieldPatch)
  │                                               useSubSelectUnion.ts:249 / :122-135
  │       iterates fieldList (from getInitBaseSelectConfig):
  │         'packageStandard'                      → fieldPatch.packageStandard       = baseModel.packageStandard
  │         { sourceField:'id',               targetField:'refMaterialSKUId' }        → fieldPatch.refMaterialSKUId          = baseModel.id
  │         { sourceField:'uuid',             targetField:'refMaterialTemplateUUID' } → fieldPatch.refMaterialTemplateUUID   = baseModel.uuid
  │         { sourceField:'purchasePrice',    targetField:'unitPrice' }               → fieldPatch.unitPrice                 = baseModel.purchasePrice
  │         { sourceField:'purchasePriceDisplay', targetField:'unitPriceDisplay' }    → fieldPatch.unitPriceDisplay          = baseModel.purchasePriceDisplay
  │
  ├─ 5. applyPatch(fieldPatch)                    useSubSelectUnion.ts:251
  │       → fnValueChange(fieldPatch)             (from MaterialRegisteredUnit props)
  │       → also pushes to ProForm via formRef.setFieldsValue() if pageMeta.parentController.formRef exists
  │
  ├─ 6. config.onBaseModelLoaded?.(baseModel, applyPatch)
  │       → MaterialRegisteredUnit.onBaseModelLoaded (if defined)
  │         for extra patches beyond fieldList (e.g. refMaterialSKUName)
  │
  └─ 7. updateSubSelects(baseModel)              useSubSelectUnion.ts:271
          → asyncFieldRef.current?.updateConfig({
              fieldName: 'refUnitUUID',
              settings: { requestData: { baseUUID: baseModel.uuid } }
            })
          reloads sub-select (unit) options filtered by the chosen SKU
```

### `applyFieldList` internals

```ts
// useSubSelectUnion.ts:122-135
function applyFieldList(
    model: Record<string, unknown>,
    fieldList: BaseSelectApiConfig['fieldList'],
    patch: Record<string, unknown>,
): void {
    if (!fieldList) return;
    for (const entry of fieldList) {
        if (typeof entry === 'string') {
            patch[entry] = model[entry] ?? '';          // same name both ways
        } else {
            patch[entry.targetField] = model[entry.sourceField] ?? '';  // rename
        }
    }
}
```

---

## Bug & Fix: `handleBaseChange` never invoked in `MaterialRegisteredUnit`

### Symptom
Re-selecting the material SKU UUID did not trigger `handleBaseChange` — `fieldList` patches were never applied.

### Root cause
`postUpdate` is the bridge that injects `postLoadHandleModule: handleBaseChange` into the base `SelectField`'s settings via `asyncFieldRef.current?.updateConfig(...)` (`useSubSelectUnion.ts:283`). Without it, `SelectField` builds its `selectHandler` with `postLoadHandleModule = undefined`, so `handleBaseChange` is never reached.

`postUpdate` was **not destructured and never called** in `MaterialRegisteredUnit.tsx`:

```ts
// Before fix — postUpdate missing
const { fieldMetaList, asyncFieldRef, handleBaseSelect, baseAdvancedModalOpen, closeBaseAdvancedModal } =
    useSubSelectUnion<MaterialSKUModel>(...)
```

### Reference pattern (`WarehouseAndAreaUnion.tsx:329-343`)
```ts
const { fieldMetaList, asyncFieldRef, postUpdate } = useSubSelectUnion<WarehouseModel>(...)

const currentWarehouseUuid = valueContent?.[controller.comWarehouseUidField] as string | undefined;
useEffect(() => {
    if (currentWarehouseUuid) {
        postUpdate();
    }
}, [currentWarehouseUuid]);
```

### Fix applied (`MaterialRegisteredUnit.tsx`)
```ts
const { fieldMetaList, asyncFieldRef, postUpdate, handleBaseSelect, baseAdvancedModalOpen, closeBaseAdvancedModal } =
    useSubSelectUnion<MaterialSKUModel>(
        controller as unknown as SubSelectUnionConfig<MaterialSKUModel>,
        valueContent,
        { fnValueChange, pageMeta, includedFieldMetaList },
    );

const currentBaseUuid = valueContent?.[controller.getBaseKeyFieldName()] as string | undefined;
useEffect(() => {
    postUpdate();
// eslint-disable-next-line react-hooks/exhaustive-deps
}, [currentBaseUuid]);
```

Called unconditionally (no uuid guard) so `postLoadHandleModule` is also wired for the fresh first-selection case, not only re-selection.

### Breakpoints to diagnose similar issues in other `SubSelectUnion` consumers
| File | Line | What to check |
|---|---|---|
| `useSubSelectUnion.ts` | 280 | Is `postUpdate` being called at all? |
| `useSubSelectUnion.ts` | 283 | Does `asyncFieldRef.current` exist? Is `postLoadHandleModule` in the settings object? |
| `SelectField.tsx` | 98 | Is `settings['postLoadHandleModule']` non-null when `buildInitSelectHandler` runs? |
| `ServiceUtilityHelper.ts` | 2021 | Is `oSettings.postLoadHandleModule` non-null inside `setSelect2ModelValue`? |
| `useSubSelectUnion.ts` | 204 | Does `handleBaseChange` get entered? |

---

## Legacy vs New UI: How `postUpdate` reaches `SubSelectUnion`

### Legacy — automatic top-down broadcast via `$refs`

In the legacy UI there is no per-component wiring. `postUpdate` propagates automatically through the Vue `$refs` tree via a single broadcast triggered by the page controller after data loads:

```
Page data loads (HTTP response arrives)
  → ServiceEditorControlHelper.postUpdateUIModel()      ServiceUiController.js:1699
      → vm.$nextTick(() => postUpdateUIModelBasic())
          → vm.getPageRef().postUpdate()                :1709
              ↓  getPageRef() returns the root AsyncPage/AsyncSection Vue component
AsyncPageElement.postUpdate(oSettings)                  AsyncPageElement.js:93
  → ServiceVueUtility.batchExecuteSubRefMethod({
        vm: vm, methodName: 'postUpdate'
    })
        ↓  iterates ALL vm.$refs on the current component
        for (key in vm.$refs)
            vm.$refs[key].postUpdate(oSettings)         ServiceHttpRequestHelper.js:5368-5388
                ↓  every child that has a postUpdate is called automatically,
                   including any SubSelectUnion component registered as a $ref
SubSelectUnion.postUpdate(oSettings)                    SubSelectUnion.js:284
  → vm.initBaseSelectMetaSettings()                     :286
      → merges postLoadHandleModule + fieldList into the base SelectField's fieldMeta.settings
  → vm.$nextTick(() => batchExecuteSubRefMethod({ methodName:'postUpdate' }))
      → fans out further to nested sub-refs (e.g. the Select2Field inside SubSelectUnion)
```

`batchExecuteSubRefMethod` (ServiceHttpRequestHelper.js:5363) is the key utility — it walks the entire `$refs` tree of a Vue component and calls the named method on every child that exposes it, recursively.

### New UI — `useEffect` centralised inside `useSubSelectUnion` (2026-11-16)

The per-consumer `useEffect` pattern was refactored into the hook itself. Consumers no longer need to call `postUpdate()` manually.

**`useSubSelectUnion.ts`** — added internally after `postUpdate` is defined:

```ts
const currentBaseUuidForEffect = (valueContent?.[config.getBaseKeyFieldName()] as string | undefined) ?? '';
useEffect(() => {
    // Guard: when addEmptyFlag is true, skip on empty uuid — mirrors legacy
    // processInitSelectConfigCore skipping fnSetInitKey when addEmptyFlag is set,
    // to avoid triggering sub-select reload with an empty parentNodeUUID.
    if (!currentBaseUuidForEffect && options.addEmptyFlag) return;
    postUpdate();
// eslint-disable-next-line react-hooks/exhaustive-deps
}, [currentBaseUuidForEffect]);
```

**`addEmptyFlag` also added to `MaterialRegisteredUnitProps`** — it was missing from the new UI despite being a base-class prop in legacy `SubSelectUnion` (line 35). Any consumer that represents an optional material selection can now pass `addEmptyFlag` to allow empty selection without triggering a sub-select reload.

Both consumers simplified:

```ts
// WarehouseAndAreaUnion.tsx — after refactor
const { fieldMetaList, asyncFieldRef } = useSubSelectUnion<WarehouseModel>(
    controller as unknown as SubSelectUnionConfig<WarehouseModel>,
    valueContent,
    { pageMeta, addEmptyFlag: checkEqualsTrue(props.addEmptyFlag) },
);
// No useEffect needed — hook handles it
```

```ts
// MaterialRegisteredUnit.tsx — after refactor
const { fieldMetaList, asyncFieldRef, handleBaseSelect, baseAdvancedModalOpen, closeBaseAdvancedModal } =
    useSubSelectUnion<MaterialSKUModel>(
        controller as unknown as SubSelectUnionConfig<MaterialSKUModel>,
        valueContent,
        { fnValueChange, pageMeta, includedFieldMetaList, addEmptyFlag: checkEqualsTrue(props.addEmptyFlag) },
    );
// No useEffect needed — hook handles it
```

### Comparison

| | Legacy | New UI (after refactor) |
|---|---|---|
| Who triggers `postUpdate` on `SubSelectUnion` | Page controller calls `getPageRef().postUpdate()` once; `batchExecuteSubRefMethod` fans it out to all `$refs` children automatically | `useSubSelectUnion` hook's internal `useEffect` handles it — no consumer action needed |
| Re-selection | Same `postUpdateUIModel` path re-fires after each data reload | `useEffect([currentBaseUuidForEffect])` re-fires when the UUID changes |
| `addEmptyFlag` guard | `processInitSelectConfigCore` skips `fnSetInitKey` when `addEmptyFlag` is set | `if (!currentBaseUuidForEffect && options.addEmptyFlag) return` inside the hook |
| Missing wiring consequence | Cannot happen — broadcast always reaches all children | Was a bug — fixed by moving into hook |
| Rule for new consumers | Nothing to do — automatic | Nothing to do — automatic (same as legacy) |

---

## Issue: `amount` Field Not Visible in `MaterialRegisteredUnit`

### Symptom

On the purchase contract material item editor (`/logistics/purchaseContractMaterialItem/:uuid/edit`), the `amount` (quantity + unit) row inside `MaterialRegisteredUnit` was not rendered.

### Root Cause

`MaterialRegisteredUnitController.hiddenAmount()` returns `true` (hidden) when `this.labelObject.amount` is falsy:

```ts
hiddenAmount(): true | undefined {
    if (this.labelObject.amount) {
        return undefined;  // show
    }
    return true;           // hide
}
```

`amount` is not in `DEFAULT_LABEL_NAMESPACES` (only `refMaterialSKUId`, `refMaterialSKUName`, `serialId`, `packageStandard`, `productionBatchNumber`). So `buildDefaultLabelObject()` never populates it. The component is opt-in: it only shows the amount field when a consumer explicitly passes `labelObject.amount`.

### Legacy Pattern

**`PurchaseContractMaterialItemControl.js`**:
```js
data: function () {
    return {
        label: PurchaseContractManager.label.purchaseContractMaterialItem,  // full flat i18n object
        ...
    };
},
getDefaultPageMeta: function () {
    return {
        labelObject: vm.label,  // passes entire i18n label object (includes `amount`)
        ...
    };
}
```

**`PurchaseContractManager.getItemControlConfig()`**:
```js
{
    fieldName: RefControl.Ids.MaterialRegisteredUnit,
    refControl: {
        id: RefControl.Ids.MaterialRegisteredUnit,
        paras: {
            ref: "materialUnion",
            labelObject: "label",   // path "label" resolves to vm.label at runtime
            ...
        }
    }
}
```

So `MaterialRegisteredUnit.labelObject` received the full i18n label object including `amount: '数量'`.

### Fix

1. Added `amount` key to both zh and en i18n files for `purchaseContractMaterialItem`:
   - `src/i18n/locales/zh/supplyChain/PurchaseContract.json` — `"amount": "数量"`
   - `src/i18n/locales/en/supplyChain/PurchaseContract.json` — `"amount": "Quantity"`

2. Updated `PurchaseContractMaterialItemController.tsx` to pass `labelObject` with `amount` in the `MaterialRegisteredUnit` refControl paras:

```ts
paras: {
    ref: 'materialUnit',
    disabledFlag: 'disableNotInInit',
    includedFieldMetaList: [MaterialRegisteredUnitStandardFieldMeta],
    labelObject: {
        amount: i18n.t('purchaseContract:purchaseContractMaterialItem.amount'),
    },
},
```

`RefControl` spreads `resolveParas(paras, ...)` onto `MaterialRegisteredUnit`, so `labelObject` from `paras` overrides the outer `labelObject` prop, giving `MaterialRegisteredUnit` its required `amount` label.

### Why Opt-In

`amount` is deliberately opt-in because not every consumer that embeds `MaterialRegisteredUnit` shows a quantity field. The legacy design required each consumer to provide `labelObject` with `amount` to activate the row. The new UI preserves this contract.

---

## Bug & Fix: `SelectField.selectHandler` always `undefined` for `postLoadHandleModule`-only fields

### Symptom

On the purchase contract material item editor page (`/logistics/purchaseContractMaterialItem/:uuid/edit`), two failures were observed in `MaterialRegisteredUnit`:

1. **Initial page load:** `useSubSelectUnion`'s internal `useEffect` fired → `postUpdate()` ran → `asyncFieldRef.current?.updateConfig(...)` was called with `postLoadHandleModule: handleBaseChange`. But when the user then selected a value in the base select field (`refMaterialSKUUUID`), `handleBaseChange` was never invoked.

2. **Manual re-selection:** After re-selecting the material SKU UUID, `useSubSelectUnion`'s `useEffect` did not re-fire and none of the hook's methods were invoked.

### Root Cause

**Primary cause — missing `hasPostLoadHandle` guard in `SelectField.tsx:73`:**

`selectHandler` is built via `useMemo` with an early-return guard:

```ts
const hasExplicitHandler = typeof settings['handler'] === 'function';
const hasPostLoad = !!(settings['postLoadUrl'] || settings['postLoadUrlBack']);
const hasKeyMapping = !!(settings['keyField'] || settings['uuidField']);
if (!hasExplicitHandler && !hasPostLoad && !hasKeyMapping) {
    return undefined;  // ← always hit for refMaterialSKUUUID
}
```

Although `getInitBaseSelectConfig()` defines `postLoadUrl: 'materialStockKeepUnit/loadModuleEditService'`, that value is **never forwarded into `fieldMeta.settings`**. In `useSubSelectUnion.ts` (lines 329-339), the block that assembles the base field's `settings` only includes:

```ts
fieldMeta.settings = {
    getMetaDataUrl: baseApiConfig.url,       // ← url, not postLoadUrl
    method: ..., requestData: ..., idField: ..., textField: ...,
    addEmptyFlag: ..., initValue: ...,
    postLoadHandleModule: handleBaseChange,  // ← this is the callback
    // postLoadUrl is NOT forwarded here — deliberately
};
```

`postLoadUrl` is absent from `fieldMeta.settings` **by design**: in the new UI, `handleBaseChange` owns the post-load HTTP request (it reads `baseApiConfig.postLoadUrl` directly at call time). Forwarding `postLoadUrl` into `fieldMeta.settings` would cause `buildInitSelectHandler` to make a redundant parallel HTTP request on every selection.

So `settings['postLoadUrl']` is `undefined` in `SelectField`, `hasPostLoad` is `false`, and — since `postLoadHandleModule` was also not checked — `selectHandler` always returned `undefined`. `onChange` on `ProFormSelect` was `undefined` and user selections triggered nothing.

**Secondary cause — stale closure on `settings` prop:**

`selectHandler` depended on `settings = fieldMeta?.settings` (the prop snapshot). When `postUpdate()` called `updateConfig({ settings: { postLoadHandleModule: handleBaseChange } })`, the callback landed in `absInput.meta.settings` (React state) — but `selectHandler` was never rebuilt because the prop reference hadn't changed. `liveSettings = getSelectSettings() ?? settings` already prefers `absInput.meta.settings`, so switching to `liveSettings` fixes this.

**Symptom B — not a separate bug:**

`useEffect` not re-firing on re-selection is structurally true (`valueContent` is a mutable object updated in-place by `deepMergeContent`, so `MaterialRegisteredUnit` never re-renders and `currentBaseUuidForEffect` never changes). However, `useEffect` is only needed for the **initial page load** wiring. Re-selection goes through:

```
User selects → ProFormSelect.onChange → selectHandler → postLoadHandleModule(uuid)
  → handleBaseChange(uuid) → applyPatch → cascade
```

Once Symptom A is fixed (`selectHandler` is no longer `undefined`), re-selection works through this direct path without `useEffect` needing to re-fire.

### Legacy Comparison

In legacy `SubSelectUnion.mergeSelectFieldMetaSettingsCore` (line 942):

```js
settings.postLoadHandleModule = settings.fnSetModel;
fieldMeta.settings = settings;
```

`postLoadHandleModule` is merged directly onto `fieldMeta.settings` **before** the component renders. The legacy select handler (in `AsyncControlElement`) looks it up at runtime on each `select2:select` event — no closure is captured, no guard can accidentally suppress it. The issue only exists in the new UI because `useMemo` introduced an explicit guard that was missing the `postLoadHandleModule` case.

### Fix Applied (`SelectField.tsx`)

Changed `selectHandler` `useMemo`:
1. Switched all reads from `settings` (prop snapshot) to `liveSettings` (prefers `absInput.meta.settings`)
2. Added `hasPostLoadHandle` guard so the handler is built when only `postLoadHandleModule` is set
3. Changed dependency from `[settings, controllerVm]` to `[liveSettings, controllerVm]`

```ts
// Before — selectHandler always undefined for refMaterialSKUUUID:
const selectHandler = useMemo(() => {
    if (!settings) return undefined;
    const hasExplicitHandler = typeof settings['handler'] === 'function';
    const hasPostLoad = !!(settings['postLoadUrl'] || settings['postLoadUrlBack']);
    const hasKeyMapping = !!(settings['keyField'] || settings['uuidField']);
    if (!hasExplicitHandler && !hasPostLoad && !hasKeyMapping) return undefined;
    return ServiceUtilityHelper.buildInitSelectHandler({
        postLoadHandleModule: settings['postLoadHandleModule'] as ((uiModel: unknown) => void) | undefined,
        // ...
    });
}, [settings, controllerVm]);

// After — handles postLoadHandleModule-only fields; reads live settings:
const selectHandler = useMemo(() => {
    if (!liveSettings) return undefined;
    const hasExplicitHandler = typeof liveSettings['handler'] === 'function';
    const hasPostLoad = !!(liveSettings['postLoadUrl'] || liveSettings['postLoadUrlBack']);
    const hasKeyMapping = !!(liveSettings['keyField'] || liveSettings['uuidField']);
    const hasPostLoadHandle = typeof liveSettings['postLoadHandleModule'] === 'function';
    if (!hasExplicitHandler && !hasPostLoad && !hasKeyMapping && !hasPostLoadHandle) return undefined;
    return ServiceUtilityHelper.buildInitSelectHandler({
        postLoadHandleModule: liveSettings['postLoadHandleModule'] as ((uiModel: unknown) => void) | undefined,
        // ...
    });
}, [liveSettings, controllerVm]);
```

### Breakpoints for Runtime Diagnosis

| Location | What to inspect |
|---|---|
| `SelectField.tsx` — `hasPostLoadHandle` line | Should be `true` for `refMaterialSKUUUID`; `liveSettings.postLoadHandleModule` should be a function |
| `SelectField.tsx` — `const onChange = selectHandler ? ...` | `selectHandler` must be defined (not `undefined`) |
| `useSubSelectUnion.ts` — `postUpdate` entry | Should be called once on initial page load via `useEffect` |
| `useSubSelectUnion.ts` — `handleBaseChange` entry | Should fire on each user selection via the `selectHandler` path |

---

## Q&A: Why `postLoadUrl` Is Absent from `fieldMeta.settings` — and Why Legacy Has No Duplicate Call

### Question

`useSubSelectUnion` (lines 327–342) intentionally does **not** forward `postLoadUrl` into `fieldMeta.settings` for the base select field, even though `baseApiConfig.postLoadUrl` is available. The fix case above notes this prevents a "redundant parallel HTTP call." Why? And does legacy have the same problem?

### Why Legacy Has No Duplicate Call

In legacy, `genDefSelect2SelectHandler` is only ever constructed when `postLoadUrl` **is** present in settings — that is the entire reason `initSelectConfig` calls it:

```js
// ServiceHttpRequestHelper.js line 2109-2112
if (!handler) {
    if (postLoadUrl) {
        handler = ServiceUtilityHelper.genDefSelect2SelectHandler(oSettings); // ← only path that builds handler
    } else { ... }
}
```

`genDefSelect2SelectHandler` fires an HTTP request to `postLoadUrl`, then passes the **fully-loaded model object** to `postLoadHandleModule` (via `setSelect2ModelValue`):

```js
// genDefSelect2SelectHandler postHandle callback (line 2960-2972):
postHandle: function(oData) {
    var uiModel = oData.content ?? oData;
    ServiceUtilityHelper.setSelect2ModelValue({
        ...
        postLoadHandleModule: oSettings.postLoadHandleModule,  // called with full model
    });
}
```

`postLoadHandleModule` in legacy is `fnSetModel`, which wraps `fnSetBaseModule`. **`fnSetBaseModule` receives a fully-loaded model and cascades sub-selects from it — it never makes another HTTP request.**

```js
// SubSelectUnion.js line 614-618 (processInitSelectConfig):
oInitSettings.fnSetModel = function(baseModule) {
    vm.fnSetBaseModule(baseModule);   // uses already-loaded model — no HTTP call
    if (baseCustomSetModel) { baseCustomSetModel(baseModule); }
};
```

**One HTTP call total.** No duplication.

### Why New UI Cannot Forward `postLoadUrl` into `fieldMeta.settings`

The new `handleBaseChange` has an **inverted design**: it owns its own HTTP fetch. It receives a raw UUID from `genDefSelect2SelectHandler` and calls `apiGet(baseApiConfig.postLoadUrl, { uuid })` itself:

```ts
// useSubSelectUnion.ts line 235:
const raw = await apiGet<Record<string, unknown>>(baseApiConfig.postLoadUrl, { uuid });
```

If `postLoadUrl` were also forwarded into `fieldMeta.settings`, the generated handler inside `buildInitSelectHandler` (`genDefSelect2SelectHandler`) would see `postLoadUrl` and fire its own `httpRequest(postLoadUrl)` on selection — that is call #1. It would then call `postLoadHandleModule(loadedModel)` i.e. `handleBaseChange(loadedModel)`. But `handleBaseChange` expects a UUID string and would call `apiGet(postLoadUrl, { uuid: loadedModel })` — that is call #2, with a broken argument.

### Summary: Design Inversion Between Legacy and New

| | Who owns the HTTP fetch | What `postLoadHandleModule` / `fnSetModel` receives |
|---|---|---|
| **Legacy** | `genDefSelect2SelectHandler` (because `postLoadUrl` is in settings) | Full loaded model object |
| **New UI** | `handleBaseChange` itself (`postLoadUrl` kept out of settings) | Raw UUID string |

The legacy design centralised the fetch in the generic handler; the new design moves it into the domain callback. Both are correct in isolation — they just cannot be mixed. Forwarding `postLoadUrl` into `fieldMeta.settings` in the new UI would revert to the legacy design for the fetch but keep the new design for the callback, causing two parallel requests and a type mismatch.

---

## Bug Investigation: `handleBaseChange` still not invoked — two remaining problems

### Problem 1 — Initial load: `postUpdate` runs but `handleBaseChange` is never called

#### Exact designed call stack (what was intended)

```
SelectField.updateConfig({ fieldName: 'refMaterialSKUUUID', settings: { getMetaDataUrl, postLoadHandleModule: handleBaseChange, initValue: uuid, ... } })
  // SelectField.tsx line 293-307
  → merges oSettings.settings into absInput.meta.settings via absInput.setMeta(...)
      // absInput.meta.settings now contains: { getMetaDataUrl, postLoadHandleModule: handleBaseChange, initValue: uuid, ... }
  → setState triggers React re-render of SelectField
      // liveSettings = getSelectSettings() now returns absInput.meta.settings (non-empty)
      // selectHandler useMemo re-runs: hasPostLoadHandle = true → buildInitSelectHandler() returns a handler
      // selectHandlerRef.current = selectHandler (line 122)
  → setTimeout(() => loadMetaData(), 0)    // SelectField.tsx line 306
      // runs after state flush; liveSettings is now the merged settings with postLoadHandleModule

  → loadMetaData()    // SelectField.tsx line 153
      // reads liveSettings = absInput.meta.settings
      // getMetaDataUrl = 'materialStockKeepUnit/searchLeanModuleListService'
      // idField = 'uuid', textField = 'name'  → branches to loadModelMetaWrapper

  → loadModelMetaWrapper(url, selectSettings)    // SelectField.tsx line 173
      → resolveFieldInitValue(selectSettings)
          // selectSettings['initValue'] = uuid (the current refMaterialSKUUUID value)
          // → returns { value: uuid, fromSettings: true }
      → applyInitKeyAndFetch(reqOpts, initValue=uuid, initFromSettings=true, selectSettings,
                             loadFn=ServiceUtilityHelper.loadModelMetaRequest)
          // SelectField.tsx line 219-261

  → applyInitKeyAndFetch(...)    // SelectField.tsx line 219
      // Wires fnSetInitKey closure onto reqOpts:
      reqOpts.fnSetInitKey = (value) => {          // line 227
          if (rawFnSetInitKey) rawFnSetInitKey(value);
          if (selectHandlerRef.current && value) {
              postLoadFiredRef.current = true;
              selectHandlerRef.current({ params: { data: { id: value } } });
              // ↑ calls the handler built by buildInitSelectHandler with postLoadHandleModule
          }
      }
      → loadModelMetaRequest(reqOpts)    // ServiceUtilityHelper.ts line 1441 (HTTP request)

  → _loadMetaRequestCore(oSettings)    // ServiceUtilityHelper.ts line 1493
      → HTTP GET materialStockKeepUnit/searchLeanModuleListService
      → on response: _renderSelectResultList(oSettings)    // line 1548

  → _renderSelectResultList(oSettings)    // ServiceUtilityHelper.ts line 1548
      // builds resultList from response
      → resolveInitValue({ initValue: uuid, resultList, fnSetInitKey: reqOpts.fnSetInitKey })
          // ServiceUtilityHelper.ts line 1627-1632

  → resolveInitValue(...)    // ServiceUtilityHelper.ts line 1644
      // oSettings.initValue = uuid (non-empty) → skips the "auto-select first" branch (line 1655)
      // oSettings.fnSetInitKeyForInvalid not set → skips invalid-replace branch (line 1662)
      // fnSetInitKey is NOT called here — initValue is already set and valid
      → returns uuid unchanged

  → _loadMetaRequestCore resolves Promise with resultList
  → applyInitKeyAndFetch .then(resultList => ...)    // SelectField.tsx line 237
      → setSelectOptions(result)    // React state update
      → if (!postLoadFiredRef.current && initValue && selectHandlerRef.current)    // line 255
          → postLoadFiredRef.current = true
          → selectHandlerRef.current({ params: { data: { id: initValue } } })
              // ↑ THIS is the actual trigger for selectHandler

  → selectHandler({ params: { data: { id: uuid } } })    // built by buildInitSelectHandler
      → genDefSelect2SelectHandler(oSettings)    // ServiceUtilityHelper.ts line 1973
          // postLoadUrl is undefined (not in fieldMeta.settings by design)
          // postLoadHandleModule = handleBaseChange (from liveSettings)
          → no postLoadUrl → skips httpRequest branch
          → postLoadHandleModule is NOT called here either
              // genDefSelect2SelectHandler only calls postLoadHandleModule via setSelect2ModelValue,
              // which is only reached when postLoadUrl triggers httpRequest
```

**CRITICAL GAP FOUND:** `genDefSelect2SelectHandler` only calls `postLoadHandleModule` inside the `if (postLoadUrl)` httpRequest branch (via `setSelect2ModelValue`). When `postLoadUrl` is absent, the generated handler sets the key value and stops — it never calls `postLoadHandleModule` directly.

Looking at `buildInitSelectHandler` / `genDefSelect2SelectHandler` (ServiceUtilityHelper.ts line 1973):

```ts
return function(e) {
    keyValue = e.params.data.id;
    // sets key value ...
    if (postLoadUrl) {
        httpRequest({ ..., postHandle: (oData) => {
            setSelect2ModelValue({ ..., postLoadHandleModule: oSettings.postLoadHandleModule });
            // ↑ postLoadHandleModule only called here, inside httpRequest.postHandle
        }});
    }
    // when postLoadUrl is absent: nothing more happens — postLoadHandleModule is never called
};
```

**Conclusion: `handleBaseChange` is never called via the `selectHandlerRef.current(...)` path, because `postLoadUrl` is absent from settings. The `selectHandler` runs but silently exits after writing the key value.**

The `postLoadHandleModule` in the new UI was designed to be called directly by the generated handler when `postLoadUrl` is absent — but `genDefSelect2SelectHandler` was not updated to support this path. The handler only calls `postLoadHandleModule` when `postLoadUrl` is present and the HTTP response arrives.

#### Why it fails in practice

**Root cause: `AsyncField.updateConfig` broadcasts to ALL children by fieldName match — but it does NOT filter by fieldName.**

```ts
// AsyncField.tsx line 130-133
const updateConfig = (oSettings?: Record<string, unknown>) => {
    childRefs.current.forEach(child => child.updateConfig(oSettings));
    // ↑ EVERY child receives the full oSettings — including fieldName: 'refMaterialSKUUUID'
};
```

`useSubSelectUnion.postUpdate()` calls:
```ts
asyncFieldRef.current?.updateConfig({
    fieldName: config.getBaseKeyFieldName(),  // 'refMaterialSKUUUID'
    settings: { ... postLoadHandleModule: handleBaseChange ... },
});
```

`AsyncField.updateConfig` forwards this object verbatim to every child. Each child's `SelectField.updateConfig` sees:

```ts
// SelectField.tsx line 293-307
function updateConfig(oSettings?: Record<string, unknown>): void {
    if (oSettings) {
        const settingsUpdate = oSettings['settings'] ?? oSettings['fieldMeta']?.['settings'];
        if (settingsUpdate) {
            const mergedSettings = ServiceUtilityHelper.extendObject(absInput.meta.settings, settingsUpdate);
            absInput.setMeta(prev => ({ ...prev, settings: mergedSettings ?? prev.settings }));
        }
    }
    setTimeout(() => { loadMetaData(); }, 0);
}
```

**Every child field (`refMaterialSKUUUID`, `refMaterialSKUId`, `packageStandard`, `refUnitUUID`, …) merges `{ postLoadHandleModule, initValue, getMetaDataUrl, idField, textField, ... }` into its own `absInput.meta.settings`.** Every child also fires `loadMetaData()`.

- Fields that have no `getMetaDataUrl` in their settings after the merge (most of them) return early — no HTTP call. OK.
- But `refMaterialSKUUUID`'s settings **do** have `getMetaDataUrl: baseApiConfig.url` — so `loadMetaData()` fires and builds `selectHandler` from the merged `liveSettings`.
- The `initValue` in those merged settings is the current UUID. `fnSetInitKey` would call `selectHandler({ params: { data: { id: uuid } } })`.
- **BUT**: because EVERY child received `postLoadHandleModule: handleBaseChange` in their settings, when any of them happen to have a `getMetaDataUrl` (or pick up one from a previous updateConfig), they will ALSO call `handleBaseChange` — duplicate invocations.

Additionally, the field-name routing means `postUpdate` is NOT targeted: the intended target is only `refMaterialSKUUUID`, but `AsyncField` cannot distinguish. The `fieldName: 'refMaterialSKUUUID'` key in `oSettings` is completely ignored by `AsyncField.updateConfig`.

**Summary of Root Cause 1:** `AsyncField.updateConfig` broadcasts indiscriminately; the `fieldName` routing key in `oSettings` from `useSubSelectUnion.postUpdate` is lost. The intended targeted update becomes a broadcast of `{ postLoadHandleModule, initValue, getMetaDataUrl }` to all children.

---

**Root cause A: `genDefSelect2SelectHandler` never calls `postLoadHandleModule` when `postLoadUrl` is absent.**

`buildInitSelectHandler` delegates to `genDefSelect2SelectHandler`. That function only calls `postLoadHandleModule` (via `setSelect2ModelValue`) inside the `if (postLoadUrl)` httpRequest branch. When `postLoadUrl` is absent from settings (intentional — owned by `handleBaseChange`), the generated handler sets the key value and exits — `postLoadHandleModule` is never called.

```ts
// genDefSelect2SelectHandler generated handler (ServiceUtilityHelper.ts ~line 1984):
return function(e) {
    keyValue = e.params.data.id;
    // ... sets key field on parentContent via setKeyHandler ...
    if (postLoadUrl) {                         // postLoadUrl is undefined for refMaterialSKUUUID
        httpRequest({ ..., postHandle: (oData) => {
            setSelect2ModelValue({
                postLoadHandleModule: oSettings.postLoadHandleModule,  // only called here
            });
        }});
    }
    // no else branch — postLoadHandleModule is never invoked when postLoadUrl is absent
};
```

So even after `selectHandlerRef.current({ params: { data: { id: uuid } } })` fires in `applyInitKeyAndFetch` (SelectField.tsx line 258), the generated handler sets the key but never invokes `handleBaseChange`. The intended call chain is broken here.

**Root cause B: `AsyncField.updateConfig` broadcasts to ALL children — `fieldName` routing key is ignored.**

```ts
// useSubSelectUnion.ts lines 327-342
for (const fieldMeta of baseFields) {
    if (fieldMeta.fieldName === baseKeyField ...) {
        fieldMeta.settings = {
            ...(fieldMeta.settings as Record<string, unknown> | undefined),
            ...
            postLoadHandleModule: handleBaseChange,  // written onto the JS object
        };
    }
}
```

`baseFields` comes from `config.getSelectFieldMetaList()`, which creates a **new array of new objects on every render** (plain class method call — no memoisation). The mutation `fieldMeta.settings = { ... }` modifies the locally-created object. This object is passed as `fieldMetaList` prop to `AsyncField`, which passes it as `fieldMeta` prop to `InputFieldUnion → SelectField`.

In `SelectField`:
```ts
const settings = fieldMeta?.settings as Record<string, unknown> | undefined;
const liveSettings = getSelectSettings() ?? settings;
```

`getSelectSettings()` prefers `absInput.meta.settings` (React state). **If `absInput.meta.settings` has any content from a prior `updateConfig` call, `liveSettings` will use that stale state object — ignoring the freshly-assembled `fieldMeta.settings` prop with `postLoadHandleModule` in it.**

The inline wiring at lines 327-342 only reaches `SelectField` if `absInput.meta.settings` is empty (i.e., `updateConfig` was never called). After the first `postUpdate()` call, `absInput.meta.settings` is populated — and the inline-wired `postLoadHandleModule` is permanently shadowed by the state.

---

### Problem 2 — Re-selection: `SelectField onChange` (line 353-355) is never invoked

#### What was assumed

After the previous fix (`hasPostLoadHandle` guard added, `liveSettings` used), `selectHandler` should be non-`undefined` for `refMaterialSKUUUID`, making `onChange` non-`undefined`, so `ProFormSelect` fires it on user selection.

#### Actual failure

`onChange` at line 353 is only defined when `selectHandler` is defined. `selectHandler` is a `useMemo` that reads `liveSettings`. The stale-settings problem (Root cause 2 above) means `liveSettings` may not contain `postLoadHandleModule` when the component renders after the initial page load — specifically:

- On initial render (before any `updateConfig`): `absInput.meta.settings` is empty → `liveSettings` falls back to `fieldMeta?.settings` from props → which contains `postLoadHandleModule: handleBaseChange` (from inline wiring at lines 327-342) → **`selectHandler` is defined**. But `liveSettings` reference changes every render (new object from `getSelectFieldMetaList()`), causing `useMemo` to re-run every render.

- After `postUpdate()` fires `updateConfig(...)`: `absInput.meta.settings` is populated with `{ getMetaDataUrl, postLoadHandleModule, initValue, ... }`. `liveSettings` now points to `absInput.meta.settings`. **This is correct and `selectHandler` should be defined.**

However, `useMemo([liveSettings, controllerVm])` — `liveSettings` is recomputed inline during render from `getSelectSettings() ?? settings`. `getSelectSettings()` returns `absInput.meta.settings` when non-empty. **`absInput.meta.settings` is a React state object that only changes reference when `setMeta` is called.** After the first `updateConfig`, subsequent renders keep the same `absInput.meta.settings` reference → `liveSettings` is stable → `useMemo` returns the same handler → `onChange` is defined.

**The actual reason `onChange` is never called** is more likely that the `ProFormSelect` is rendered inside a `ProForm` / `BetaSchemaForm` that manages its own `onChange` internally for form state, and the `fieldProps.onChange` prop is being overridden or not propagated by Ant Design Pro's form wrapper. Or: `ProFormSelect` may not pass `fieldProps.onChange` through to the underlying `Select` component.

**Verification (confirmed by ProFormSelect source analysis):** `fieldProps.onChange` IS forwarded by `ProFormSelect` through `createField.js`. The `createField` wrapper spreads `fieldProps` after its own internal `onChange`, so `fieldProps.onChange` overwrites the wrapper — the underlying antd Select receives our callback directly. The problem is NOT `ProFormSelect` swallowing `onChange`.

**Actual cause for Problem 2:** `onChange` at line 353 was conditionally `undefined` when `selectHandler` was `undefined`. `ProFormSelect` memoizes `fieldFieldProps` via `useDeepCompareMemo` — if `onChange` was `undefined` on the first render, the memoized field props keep `undefined` even after `selectHandler` becomes defined on a subsequent render. So the user's selection arrives with no `onChange` registered on the antd Select.

---

### Summary of Issues and Fixes Applied

| Issue | Root cause | Fix applied |
|---|---|---|
| `handleBaseChange` not invoked (initial load AND re-selection) | `genDefSelect2SelectHandler` only calls `postLoadHandleModule` inside the `if (postLoadUrl)` httpRequest branch. When `postLoadUrl` is absent, the generated handler exits after writing the key — `postLoadHandleModule` never called | Added `else if (oSettings.postLoadHandleModule)` branch in `genDefSelect2SelectHandler` to call `postLoadHandleModule(keyValue)` directly |
| `onChange` undefined on re-selection | `onChange` was conditionally `undefined` when `selectHandler` was undefined; `ProFormSelect.useDeepCompareMemo` memoized `undefined` for `onChange` from first render | Changed `onChange` to always be a stable function that reads `selectHandlerRef.current` at call time |

### Fix 1 — `ServiceUtilityHelper.ts` (`genDefSelect2SelectHandler`)

Added else branch after `if (postLoadUrl)` block (line ~2026):

```ts
if (postLoadUrl) {
    httpRequest({ ..., postHandle: (oData) => {
        setSelect2ModelValue({ ..., postLoadHandleModule: oSettings.postLoadHandleModule });
    }});
} else if (oSettings.postLoadHandleModule) {
    // No postLoadUrl — call postLoadHandleModule directly with the selected key value.
    // This path is used by useSubSelectUnion where handleBaseChange owns its own HTTP fetch
    // and only needs the selected UUID forwarded to it.
    oSettings.postLoadHandleModule(keyValue);
}
```

### Fix 2 — `SelectField.tsx` (`onChange`)

Changed `onChange` from conditional to always-stable (line ~353):

```ts
// Before — undefined when selectHandler undefined; ProFormSelect memoizes undefined:
const onChange = selectHandler
    ? (value: unknown) => { selectHandler({ params: { data: { id: value } } }); }
    : undefined;

// After — always a stable function; reads selectHandlerRef.current at call time:
const onChange = (value: unknown) => {
    if (selectHandlerRef.current) {
        selectHandlerRef.current({ params: { data: { id: value } } });
    }
};
```

### Resulting call stack after both fixes

```
[user selects a value in refMaterialSKUUUID dropdown]
  → antd Select fires onChange(selectedUUID)
  → SelectField onChange (always-stable) invokes selectHandlerRef.current({ params: { data: { id: uuid } } })
  → genDefSelect2SelectHandler generated handler:
      → sets key value on parentContent (if setKeyHandler / resolvedKeyField configured)
      → postLoadUrl is absent → else if (postLoadHandleModule)
          → oSettings.postLoadHandleModule(keyValue)   ← handleBaseChange(uuid)  ✓

[initial page load — selectHandler is built from inline-wired fieldMeta.settings]
  → applyInitKeyAndFetch .then: selectHandlerRef.current({ params: { data: { id: uuid } } })
  → same path as above → handleBaseChange(uuid)  ✓
```


---

## Q&A: Why `onChange` in `SelectField` was not invoked on user selection, and what `createField.js` is

### What `createField.js` is

`createField.js` is **not** a file in the new UI project source. It is part of the npm package `@ant-design/pro-form@2.32.0`, located at:

```
node_modules/@ant-design/pro-form/es/BaseForm/createField.js
```

It is the internal HOC that wraps every `ProForm*` field component (including `ProFormSelect`) with `Form.Item` integration, width handling, and an `onChange` wrapper. It was read during this investigation to understand how `ProFormSelect` forwards `fieldProps.onChange` to the underlying antd `Select`.

### Does `ProFormSelect` forward `fieldProps.onChange`?

Yes — confirmed by reading `createField.js` source. The relevant lines (simplified):

```js
// createField.js — internal onChange wrapper
var onChange = useRefFunction(function (...restParams) {
    if (getFormItemProps || getFieldProps) forceUpdateByOnChange([]);
    fieldProps?.onChange?.call(fieldProps, ...restParams);  // calls fieldProps.onChange
});

// fieldFieldProps assembled for the underlying Field:
var fieldFieldProps = {
    onChange: onChange,   // internal wrapper set first
    allowClear,
    ...fieldProps,        // fieldProps spread AFTER — fieldProps.onChange OVERWRITES the wrapper
    style,
    className,
};
```

Because `fieldProps` is spread **after** `onChange: onChange`, if `fieldProps` contains an `onChange` key it replaces the wrapper. The underlying antd `Select` receives our `fieldProps.onChange` directly. `ProFormSelect` does NOT swallow it.

### Why `onChange` was not invoked anyway — the real cause

The breakpoint at line 353–355 was never hit because **`onChange` itself was `undefined`**, so `ProFormSelect` rendered with no `onChange` on the antd `Select` at all.

`onChange` was conditionally defined:

```ts
// Before fix:
const onChange = selectHandler
    ? (value: unknown) => { selectHandler({ params: { data: { id: value } } }); }
    : undefined;
```

If `selectHandler` was `undefined` at first render — which it was, because `postLoadHandleModule` had not yet been written into `absInput.meta.settings` by `updateConfig` — then `onChange` was `undefined`.

`ProFormSelect`'s `createField.js` memoizes `fieldFieldProps` with `useDeepCompareMemo`. `onChange` is one of its dependencies. Because our `fieldProps.onChange` overrides the internal wrapper (spread order above), the `onChange` that ends up in `fieldFieldProps` is our value — `undefined`. Once memoized as `undefined`, the antd `Select` is rendered without `onChange` and never gets one, even after `selectHandler` is later built by a re-render.

### Fix applied (`SelectField.tsx`)

Changed `onChange` to always be a **stable non-null function** that reads `selectHandlerRef.current` at call time:

```ts
// After fix:
const onChange = (value: unknown) => {
    if (selectHandlerRef.current) {
        selectHandlerRef.current({ params: { data: { id: value } } });
    }
};
```

`ProFormSelect` memoizes a non-null `onChange` from the first render. Every user selection reaches it. At call time, `selectHandlerRef.current` holds the latest `selectHandler` — the ref is kept in sync on every render at line 122 (`selectHandlerRef.current = selectHandler`). So even if `selectHandler` was `undefined` on first render but is built later after `updateConfig`, the ref reflects the latest value and the call succeeds.

---

## Bug Investigation — Session 3: `selectHandlerRef.current` null on re-selection (new symptom after Session 2 fix)

### Observed symptom

After the Session 2 fix, `onChange` is now a stable function and IS invoked when the user changes selection. But `selectHandlerRef.current` is **null** inside it — so `handleBaseChange` is still not called.

### Why `selectHandlerRef.current` is null

`selectHandlerRef.current = selectHandler` runs on every render (line 122). So for `selectHandlerRef.current` to be null, `selectHandler` must be `undefined` on the render that last occurred before the user clicked.

`selectHandler` is a `useMemo` with deps `[liveSettings, controllerVm]`:

```ts
const liveSettings = getSelectSettings() ?? settings;
// ...
const selectHandler = useMemo(() => {
    const hasPostLoadHandle = typeof liveSettings['postLoadHandleModule'] === 'function';
    if (!hasExplicitHandler && !hasPostLoad && !hasKeyMapping && !hasPostLoadHandle) {
        return undefined;   // ← exits here when no trigger condition is met
    }
    // ... build handler
}, [liveSettings, controllerVm]);
```

`liveSettings = getSelectSettings() ?? settings`. `getSelectSettings()` returns `absInput.meta.settings` when non-empty, else `absInput.meta.fieldMeta?.settings`.

`useMemo` re-computes only when `liveSettings` reference changes. For `selectHandler` to be rebuilt after `updateConfig` merges `postLoadHandleModule`, `liveSettings` (= `absInput.meta.settings`) must be a **new object reference**.

### Root cause: `extendObject` mutates in place — same reference returned

`SelectField.updateConfig` (line 301-303 before fix):

```ts
const mergedSettings = ServiceUtilityHelper.extendObject(absInput.meta.settings, settingsUpdate);
absInput.setMeta(prev => ({ ...prev, settings: mergedSettings ?? prev.settings }));
```

`extendObject` internally calls `traverseObjProperties` and does `baseObject![obj.key] = obj.value` — it **mutates the input object in place** and returns the same reference. So `mergedSettings === absInput.meta.settings` (same object). Even though the settings now contain `postLoadHandleModule`, `liveSettings` on the next render is the same reference. React's `useMemo` sees no change in deps → `selectHandler` is NOT rebuilt → stays `undefined` → `selectHandlerRef.current` is null.

The `setMeta` call still triggers a re-render (the outer `meta` object is new via spread), but `liveSettings` reference is unchanged so the memo skips re-computation.

### Why the `fieldMeta` watch path works but `updateConfig` path does not

The `AbsInput` fieldMeta watch (AbsInput.tsx line 148–155):

```ts
useEffect(() => {
    const newSettings = fieldMeta?.['settings'];
    setMeta(prev => ({ ...prev, settings: newSettings }));
}, [fieldMeta]);
```

`useSubSelectUnion` assigns `fieldMeta.settings = { ... }` inline (lines 329–341 of useSubSelectUnion.ts) — an **object literal**, new reference on every render. So when `fieldMeta` changes (new array → new fieldMeta objects), `newSettings` is also a new object → `meta.settings` gets a new reference → `useMemo([liveSettings])` re-computes → `selectHandler` is rebuilt correctly.

The `updateConfig` path skips this because it mutates the existing `meta.settings` object rather than creating a new one.

### Fix applied (`SelectField.tsx` — `updateConfig`, line 302)

Spread `absInput.meta.settings` into a new object before passing to `extendObject`:

```ts
// Before (same reference returned, useMemo not re-triggered):
const mergedSettings = ServiceUtilityHelper.extendObject(absInput.meta.settings, settingsUpdate);

// After (new reference, useMemo re-triggers):
const mergedSettings = ServiceUtilityHelper.extendObject(
    { ...absInput.meta.settings },
    settingsUpdate as Record<string, unknown>,
);
```

Same fix applied to the `fieldMeta` branch (line 296) for the same reason.

**Why not fix `extendObject` itself?** `extendObject` is used in many places across the codebase; changing its mutation semantics would require auditing every call site. The minimal safe fix is at the `updateConfig` call site.

### Summary table (all 3 sessions)

| # | Problem | Root Cause | Fix File | Fix |
|---|---|---|---|---|
| 1 | `handleBaseChange` never invoked on load | `genDefSelect2SelectHandler` exits silently when no `postLoadUrl`; `postLoadHandleModule` never called | `ServiceUtilityHelper.ts` | Added `else if (postLoadHandleModule)` branch |
| 2 | `onChange` breakpoint never hit on re-selection | `onChange` was `undefined` at first render; `useDeepCompareMemo` memoized it as `undefined` permanently | `SelectField.tsx` | Made `onChange` always-stable function reading `selectHandlerRef.current` at call time |
| 3 | `selectHandlerRef.current` null when `onChange` fires | `extendObject` mutates in place; same reference returned; `useMemo([liveSettings])` not re-triggered | `SelectField.tsx` | Spread `absInput.meta.settings` into new object before `extendObject` |

---

## Session 4 — getFieldKey fallback + applyPatch UI update (2026-11-18 / 2026-11-19)

### Bug 4a: `buildInitSelectHandler` always throws `para3MissOrConfigSelectField`

**Symptom**: On initial page load, `ServiceUtilityHelper.buildInitSelectHandler` raised `para3MissOrConfigSelectField` for `refMaterialSKUUUID`. Runtime log showed `liveSettings` only contained `idField` and `textField` — no `keyField` or `uuidField`.

**Root cause**: The legacy `Select2Field.getFieldKey()` (AsyncControlElement.js ~676) had a 3-tier fallback:
1. `settings.uuidField` — explicit override
2. `fieldMeta.fieldKey` — meta-level key
3. `fieldMeta.fieldName` — the field's own name (the missing tier)

The new `SelectField.tsx` read only `liveSettings['keyField'] ?? liveSettings['uuidField']` for `fieldName` passed to `buildInitSelectHandler`. When neither was in settings, `fieldName` was `undefined` and the function always threw.

**Fix**: Added local `getFieldKey()` in `SelectField.tsx` mirroring the legacy override exactly. Used it for both the `hasKeyMapping` guard and `fieldName` in `buildInitSelectHandler`.

```ts
// Legacy equivalent: Select2Field.getFieldKey() (AsyncControlElement.js ~676)
function getFieldKey(): string | undefined {
    const settingsUuidField = liveSettings?.['uuidField'] as string | undefined;
    if (settingsUuidField) return settingsUuidField;
    return absInput.getFieldKey(); // fieldMeta.fieldKey ?? fieldMeta.fieldName
}
// Usage:
const hasKeyMapping = !!(liveSettings['keyField'] || getFieldKey());
// ...
fieldName: getFieldKey(),
```

**Files**: `src/components/control/SelectField.tsx`

---

### Bug 4b: `buildInitSelectHandler` enters wrong branch when only `postLoadHandleModule` is set

**Symptom**: After bug 4a was fixed, `genDefSelect2SelectHandler` was not entered for `refMaterialSKUUUID`. The field had `postLoadHandleModule` but no `postLoadUrl`, so `hasPostLoad` was false and the simple `else if (fieldName && parentContent)` branch ran — which only called `setFieldValueWrapper` and ignored `fieldList`, `postLoadHandleModule`, and all other settings.

**Root cause**: `buildInitSelectHandler` only routed to `genDefSelect2SelectHandler` when `postLoadUrl` or `postLoadUrlBack` was present. The `postLoadHandleModule`-only case (used by `useSubSelectUnion`) was not handled. `genDefSelect2SelectHandler` already has an internal branch at line 2026–2030 for this case: it calls `postLoadHandleModule(keyValue)` directly when `postLoadUrl` is absent.

**Fix**: Added `hasPostLoadHandle` check alongside `hasPostLoad`:

```ts
const hasPostLoadHandle = typeof oSettings.postLoadHandleModule === 'function';
if (hasPostLoad || hasPostLoadHandle) {
    handler = genDefSelect2SelectHandler(...);
} else if (fieldName && parentContent) {
    // simple write-back only
}
```

**Files**: `src/services/ServiceUtilityHelper.ts`

---

### Bug 4c: Correct patch produced but UI text fields not updated after SKU selection

**Symptom**: `applyFieldList` produced the correct patch `{packageStandard, refMaterialSKUId, refMaterialTemplateUUID, unitPrice, unitPriceDisplay}` but the sibling text fields in the form did not reflect the new values.

**Root cause — two layered gaps**:

1. `useSubSelectUnion.applyPatch` opened with `if (!fnValueChange) return` — this silently discarded the patch (and skipped `formRef.setFieldsValue`) whenever `fnValueChange` was absent.

2. `RefControl.tsx` rendered `MaterialRegisteredUnit` without passing `fnValueChange`. Legacy Vue mutated the controller's reactive data directly via `SubSelectUnion.fnSetModel`; in React the equivalent (`fnValueChange` + `formRef.setFieldsValue`) was never wired up through `RefControl`.

**Complete data flow after fix**:

```
User selects refMaterialSKUUUID in SelectField
  └─ selectHandler (buildInitSelectHandler)
       └─ genDefSelect2SelectHandler
            ├─ setFieldValueWrapper → parentContent.refMaterialSKUUUID = uuid
            └─ postLoadHandleModule(uuid)
                 └─ handleBaseChange(uuid) in useSubSelectUnion
                      ├─ applyPatch({ refMaterialSKUUUID: uuid })
                      ├─ apiGet(postLoadUrl, { uuid })
                      ├─ applyFieldList(skuModel, fieldList, patch)
                      └─ applyPatch(patch)
                           ├─ fnValueChange?.(patch)
                           │    └─ Object.assign(parentContent[uiModelSubPath], patch)
                           └─ formRef.setFieldsValue({ uiModelSubPath: patch })
```

**Fix Part 1 — `useSubSelectUnion.ts`**: Removed `if (!fnValueChange) return` guard; changed to `fnValueChange?.(patch)` (optional); `formRef.setFieldsValue` now always runs when `formRef` exists.

**Fix Part 2 — `RefControl.tsx`**: Derived `fnValueChange` from `pageMeta.parentController` and passed it to `MaterialRegisteredUnit`. Mutates `parentContent[uiModelSubPath]` in place (data model) then calls `formRef.setFieldsValue` (ProForm UI).

**Files**: `src/components/control/useSubSelectUnion.ts`, `src/components/control/RefControl.tsx`

---

### Summary table (all 4 sessions)

| # | Problem | Root Cause | Fix File | Fix |
|---|---|---|---|---|
| 1 | `handleBaseChange` never invoked on load | `genDefSelect2SelectHandler` exits silently when no `postLoadUrl`; `postLoadHandleModule` never called | `ServiceUtilityHelper.ts` | Added `else if (postLoadHandleModule)` branch |
| 2 | `onChange` breakpoint never hit on re-selection | `onChange` was `undefined` at first render; `useDeepCompareMemo` memoized it as `undefined` permanently | `SelectField.tsx` | Made `onChange` always-stable function reading `selectHandlerRef.current` at call time |
| 3 | `selectHandlerRef.current` null when `onChange` fires | `extendObject` mutates in place; same reference returned; `useMemo([liveSettings])` not re-triggered | `SelectField.tsx` | Spread `absInput.meta.settings` into new object before `extendObject` |
| 4a | `buildInitSelectHandler` always throws | Missing tier-3 fallback in `getFieldKey()` — `fieldMeta.fieldName` never tried | `SelectField.tsx` | Added local `getFieldKey()` mirroring legacy `Select2Field.getFieldKey()` |
| 4b | Wrong handler branch when only `postLoadHandleModule` set | `hasPostLoad` only checked `postLoadUrl`/`postLoadUrlBack`; `postLoadHandleModule`-only case fell through to simple write-back | `ServiceUtilityHelper.ts` | Added `hasPostLoadHandle` to entry condition for `genDefSelect2SelectHandler` |
| 4c | Patch produced but UI text fields not updated | `applyPatch` exited early when `fnValueChange` absent; `RefControl` never passed `fnValueChange` to `MaterialRegisteredUnit` | `useSubSelectUnion.ts`, `RefControl.tsx` | Removed early-exit guard; derived and wired `fnValueChange` in `RefControl` |

---

## Bug Investigation — Session 5: `RefControl.derivedFnValueChange` double sub-path extraction (2026-11-22)

### Symptom

Runtime data inspection showed:

```
uiModelSubPath = 'purchaseContractMaterialItemUIModel'
parentContent  = { splitEnableFlag: 1, parentDocId: 'PU202505280002', ... }
```

`parentContent` is already the sub-node. `derivedFnValueChange` tries `parentContent['purchaseContractMaterialItemUIModel']` → `undefined` → `Object.assign(undefined, patch)` = no-op. `formRef.setFieldsValue({ purchaseContractMaterialItemUIModel: patch })` sets the form at the wrong nesting level. The patch is silently lost.

### Full pipeline trace

```
ServiceEditController.buildAsyncPageMeta()
  pageMeta.parentContent = top-level record
    { purchaseContractMaterialItemUIModel: { splitEnableFlag:1, ... } }
  pageMeta.parentController = DocItemEditController

  ↓

AsyncSectionFactory.getSectionParentContent()       ← FIRST extraction (correct)
  fetchObjValueByPath(parentContent, 'purchaseContractMaterialItemUIModel')
  → returns sub-object { splitEnableFlag:1, ... }
  → passed as `parentContent` prop to AsyncEditSection → AsyncEditUnion → AsyncField

  ↓

AsyncField.tsx lines ~167-170                       ← SECOND extraction (the bug)
  refParentContent =
    parentContentPath && parentContent
      ? parentContent['purchaseContractMaterialItemUIModel']  ← key on sub-object = undefined
      : parentContent
  → falls back to parentContent (still the sub-object)
  → passes sub-object as `parentContent` to RefControl

  ↓

RefControl.derivedFnValueChange lines 103-105       ← THIRD extraction (symptom)
  const sub = parentContent['purchaseContractMaterialItemUIModel']  ← undefined
  Object.assign(undefined, patch)  = no-op; patch lost
  formRef.setFieldsValue({ purchaseContractMaterialItemUIModel: patch })  = wrong level
```

### How `uiModelSubPath` is resolved

`DocItemEditController.getUIModelSubPath()` (`DocItemEditController.ts:66–68`):
```ts
getUIModelSubPath(): string | undefined {
    return this.getServiceManager()?.getItemNodeSubPath();
}
```
`PurchaseContractManager.getItemNodeSubPath()` returns `'purchaseContractMaterialItemUIModel'`.

### Why it worked in legacy — `uiModelSubPath` did not exist

A grep for `getUIModelSubPath` / `uiModelSubPath` returns **zero results** across all legacy JS files. The concept was introduced in the new React migration. In legacy:

- `AsyncSectionFactory.getSectionParentContent()` drilled into `purchaseContractMaterialItemUIModel` exactly as in the new UI.
- The resulting sub-object was passed as `:parent-content` down through `AsyncEditSection → AsyncField → <ref-control>`. `RefControl` received the **already-extracted sub-node**.
- `RefControl` (legacy) called `vm.$set(parentContent, fieldName, newValue)` **directly on the sub-node** — no second drill-down. Vue's shared object reference kept `vm.content.purchaseContractMaterialItemUIModel` in sync automatically.

There was no `uiModelSubPath` logic in `derivedFnValueChange` because Vue 2 reactivity through shared references made it unnecessary.

### Root cause

`RefControl.derivedFnValueChange` (lines 95–113) introduced a `uiModelSubPath` drill-down that **has no legacy equivalent**. By the time `parentContent` arrives at `RefControl`, `AsyncSectionFactory` has already extracted the sub-node. The `uiModelSubPath` branch attempts a second extraction on an already-extracted object.

The same misassumption exists in `AsyncField.tsx` lines ~167–170 (`refParentContent` computation): it tries to drill down by `parentContentPath` even though `parentContent` arriving at that point is already the sub-node.

### Fix direction (not yet applied)

The fix belongs in `RefControl.derivedFnValueChange`. Since `parentContent` is always the already-extracted sub-node by the time it arrives, the correct behavior is:

```ts
// Always patch directly onto parentContent — it is already the sub-node.
if (parentContent) {
    Object.assign(parentContent, patch);
}
// Push into ProForm at the flat level (no uiModelSubPath wrapper).
parentCtrl.formRef?.current?.setFieldsValue(patch);
```

The entire `if (uiModelSubPath)` branch should be removed from `derivedFnValueChange`. The `uiModelSubPath` variable (and `getUIModelSubPath()` call) can also be dropped from that callback since they serve no purpose given the actual data flow.

### Fix applied (2026-11-23)

**Root**: `AsyncSectionFactory.getSectionParentContent()` is the single correct extraction point (identical to legacy `AsyncPageElement.js:3336–3343`). Once it consumes `parentContentPath`, downstream components receive the already-extracted sub-node and must not drill again.

**`AsyncField.tsx` lines 165–170** — removed `refParentContent` drill-down:
```ts
// Before — tried to drill down on already-extracted content:
const refParentContent: Record<string, unknown> =
    parentContentPath && parentContent
        ? ((parentContent as Record<string, unknown>)[parentContentPath] ...) ?? parentContent
        : parentContent;

// After — parentContent is already the sub-node:
const refParentContent = parentContent as Record<string, unknown>;
```

**`RefControl.tsx` lines 95–113** — removed `uiModelSubPath` branch; always patch flat:
```ts
// Before — re-drilled into parentContent[uiModelSubPath]:
const uiModelSubPath = parentCtrl.getUIModelSubPath?.();
if (uiModelSubPath) { Object.assign(parentContent[uiModelSubPath], patch); }
formRef.setFieldsValue({ [uiModelSubPath]: patch });

// After — patch directly onto the sub-node:
if (parentContent) { Object.assign(parentContent, patch); }
parentCtrl.formRef?.current?.setFieldsValue(patch);
```

Note: `parentContentPath` still flows into `AsyncField` from `AsyncEditUnion` for `buildNamePath` (ProForm field name registration) — that path is a form concern, not a data drill-down, and is unchanged.

---

## Bug Investigation — Session 6: `useSubSelectUnion.applyPatch` still wraps with `uiModelSubPath` (2026-11-23)

### Symptom

After the Session 5 fix, `refMaterialSKUId`, `refMaterialSKUName`, `packageStandard` values exist in `parentContent` at runtime but the UI text fields do not update after SKU selection. `formRef.current` observed as `null` at `RefControl.derivedFnValueChange` line 102.

### Two separate issues

**Issue 1 — `useSubSelectUnion.applyPatch` still has the `uiModelSubPath` wrap (lines 215–220)**

The same double-extraction bug fixed in `RefControl` was still present in `useSubSelectUnion.applyPatch`. After the HTTP fetch completes in `handleBaseChange`, `applyPatch` reads `parentCtrl.getUIModelSubPath()` = `'purchaseContractMaterialItemUIModel'` and wraps the patch:
```ts
formRefCurrent.setFieldsValue({ purchaseContractMaterialItemUIModel: patch })
```
But the ProForm's field names are registered flat (e.g. `refMaterialSKUId`, not `purchaseContractMaterialItemUIModel.refMaterialSKUId`) — the wrapped path resolves nothing and the UI does not update.

**Issue 2 — `formRef.current` null at `RefControl.derivedFnValueChange`**

`RefControl.derivedFnValueChange` calls `parentCtrl.formRef?.current?.setFieldsValue(patch)` synchronously when `fnValueChange` fires. For `MaterialRegisteredUnit`, `fnValueChange` is the `derivedFnValueChange` passed from `RefControl`. This fires as part of the synchronous `applyPatch({ [baseKeyField]: uuid })` call at the top of `handleBaseChange` — before the HTTP fetch and before ProForm has necessarily completed its first paint. `formRef.current` can be null at that moment.

The authoritative `setFieldsValue` call for field-list patches is in `useSubSelectUnion.applyPatch` (called after the HTTP fetch), not in `derivedFnValueChange`. So `formRef` being null at `RefControl` is not the primary problem — fixing Issue 1 restores field rendering.

### Fix applied — `useSubSelectUnion.ts` `applyPatch`

Removed `uiModelSubPath` branch; always set form values flat:
```ts
// Before:
const uiModelSubPath = parentCtrl?.getUIModelSubPath?.();
const formPatch = uiModelSubPath ? { [uiModelSubPath]: patch } : patch;
formRefCurrent.setFieldsValue(formPatch);

// After:
formRefCurrent.setFieldsValue(patch);
```

**This fix was incorrect and was reverted in Session 7.**

---

## Bug Investigation — Session 7: ProForm path mismatch — flat vs nested field registration (2026-11-23)

### Root cause

Two concerns were conflated in Sessions 5–6:

| Concern | Correct path | Reason |
|---|---|---|
| **Data model mutation** | Flat: `Object.assign(parentContent, patch)` | `parentContent` is already the sub-node |
| **ProForm re-render** | Nested: `setFieldsValue({ [uiModelSubPath]: patch })` | ProForm fields are registered at nested path |

ProForm `initialValues` from `buildInitialValues()` is the full backend response: `{ purchaseContractMaterialItemUIModel: { refMaterialSKUId:..., ... } }`. The outer `AsyncEditUnion` passes `parentContentPath='purchaseContractMaterialItemUIModel'` to its `AsyncField`, whose `buildNamePath` produces `['purchaseContractMaterialItemUIModel', 'refMaterialSKUId']`. That is the path ProForm knows each field by.

`MaterialRegisteredUnit`'s own inner `AsyncField` (line 676–684) has **no** `parentContentPath`, so its `buildNamePath` produces flat `['refMaterialSKUId']`. But ProForm does not know a field at that path — it only knows the nested path. So `setFieldsValue({ refMaterialSKUId: 'AF004C01' })` silently resolves nothing.

### Fix applied (Session 7)

**`useSubSelectUnion.ts` `applyPatch`** — restore `uiModelSubPath` wrap, but comment distinguishes the two concerns:
- `fnValueChange?.(patch)` — data model mutation, always flat (sub-node already extracted)
- `setFieldsValue({ [uiModelSubPath]: patch })` — ProForm re-render, needs nested wrap

**`RefControl.tsx` `derivedFnValueChange`** — same split:
- `Object.assign(parentContent, patch)` — flat, correct
- `setFieldsValue({ [uiModelSubPath]: patch })` — nested, correct for ProForm

Both files now use `getUIModelSubPath()` **only** for the ProForm path, not for the data mutation.

---

## Bug Investigation — Session 8: Circular reference in `fieldMeta.settings` → `formRef.current` always null (2026-11-23)

### Root cause

After Session 7's fix, `formRef.current` was always null at `useSubSelectUnion.ts` line 219 (and `RefControl.tsx` line 108). The user confirmed `formRefCurrent` was never truthy at runtime. The console showed:

```
Warning: There may be circular references
deepEqual @ chunk-E3YQJRYH.js
...
(anonymous) @ SelectField.tsx:244
applyInitKeyAndFetch @ SelectField.tsx:228
loadModelMetaWrapper @ SelectField.tsx:202
loadMetaData @ SelectField.tsx:153
(anonymous) @ SelectField.tsx:338   ← updateConfig setTimeout callback
```

ProForm's `useDeepCompareMemo` deep-compares `fieldProps` / `settings` on every update. When comparing settings for the `refMaterialSKUUUID` base select field, it traverses `postLoadHandleModule: handleBaseChange`. `handleBaseChange` was a `useCallback` whose dependency array included `pageMeta` and `fnValueChange`. This caused the closure to directly capture `pageMeta`, which held `parentController`, which held `formRef`, creating:

```
handleBaseChange closure
  → pageMeta
    → parentController (the DocItemEditController instance)
      → formRef
        → ...back to controller...
```

`useDeepCompareMemo` hit this cycle, printed the warning, and bailed out of the comparison — ProForm never re-rendered with the updated settings, so `formRef.current` stayed null throughout.

### Why `formRef.current` is null (not `EditPanel` failing to wire it)

`EditPanel.tsx` line 204 wires `controller.formRef = formRef` synchronously during render, before ProForm mounts. The ref is assigned. But because `useDeepCompareMemo` bails out on the circular reference, the `loadMetaData` / `updateConfig` path that reads `formRef.current` runs before ProForm has mounted and populated `formRef.current`. The underlying cause is ProForm bailing early due to the circular reference, not the assignment timing.

### Fix applied (Session 8) — `useSubSelectUnion.ts`

**Root fix: break the circular chain using `useRef`.**

Instead of `handleBaseChange` closing over `pageMeta` and `fnValueChange` directly (which flows into `fieldMeta.settings`), store them in refs and read the refs at call time:

```ts
// At top of useSubSelectUnion hook:
const fnValueChangeRef = useRef(fnValueChange);
fnValueChangeRef.current = fnValueChange;
const pageMetaRef = useRef(pageMeta);
pageMetaRef.current = pageMeta;

// In handleBaseChange:
// Before: fnValueChange?.(patch)  pageMeta?.parentController
// After:  fnValueChangeRef.current?.(patch)  pageMetaRef.current?.parentController
```

The `useCallback` dependency array for `handleBaseChange` dropped `fnValueChange` and `pageMeta`:
```ts
// Before: }, [config, fnValueChange, pageMeta, updateSubSelects]);
// After:  }, [config, updateSubSelects]);
```

This means `fieldMeta.settings.postLoadHandleModule` is now a stable function that reads refs at call time. The settings object no longer holds a live `pageMeta` reference — `useDeepCompareMemo` can deep-compare without hitting any circular chain, ProForm mounts correctly, and `formRef.current` is populated after mount.

---

## Bug Investigation — Session 9: Fields render empty — `parentContentPath` not threaded to inner `AsyncField` (2026-11-23)

### Root cause

After Session 8, the `formRef.current` null issue was addressed. But `refMaterialSKUId`, `packageStandard` etc. still rendered empty. The DOM confirmed the fields exist and are visible — they just show `value=""`.

**How ProForm controls the value**: `InputField` renders `<ProFormText name={namePath} .../>`. ProForm resolves the initial display value from its form store (`initialValues`), not from `parentContent` passed through props. The `fieldValue` computed in `InputFieldUnion` from `fetchObjValueByPath(parentContent, fieldName)` is computed but never passed into the ProForm field.

**The name registration mismatch**: The outer `AsyncEditUnion` passes `parentContentPath='purchaseContractMaterialItemUIModel'` to its `AsyncField`. That outer `AsyncField`'s `buildNamePath` produces `['purchaseContractMaterialItemUIModel', 'refMaterialSKUId']`. ProForm's `initialValues` tree has the field at this nested path.

`MaterialRegisteredUnit`'s inner `AsyncField` received **no `parentContentPath`** (not threaded from `RefControl` or outer `AsyncField`). Its `buildNamePath` produced flat `['refMaterialSKUId']`. ProForm finds no registered field at the flat path in its form store → shows empty.

### Fix applied (Session 9)

Thread `parentContentPath` through the full chain:

1. **`AsyncField.tsx`** — pass `parentContentPath` to both `RefControl` renders (non-separator path)
2. **`RefControl.tsx`** — add `parentContentPath` to props interface, destructure, pass to `MaterialRegisteredUnit`
3. **`MaterialRegisteredUnit.tsx`** — add `parentContentPath` to `MaterialRegisteredUnitProps`, destructure, pass to its inner `AsyncField`

With `parentContentPath='purchaseContractMaterialItemUIModel'` flowing into the inner `AsyncField`, `buildNamePath('refMaterialSKUId')` returns `['purchaseContractMaterialItemUIModel', 'refMaterialSKUId']` — matching exactly where ProForm has the initial value and where `setFieldsValue` writes updates.


## Follow-up fix — warehouse base callback lost during settings updates (2026-12-08)

An options-only SelectField.updateConfig could merge against empty internal settings and shadow the postLoadHandleModule supplied through fieldMeta.settings. The select then stored the warehouse UUID through the key-only fallback, without loading the warehouse model or populating mapped fields. A rendered regression against the original source reproduced zero model-load callback invocations after selection.

SelectField now merges partial updates against synchronous effective settings, reconciles changed props, and accepts explicit empty settings. It retains callbacks during consecutive updates and avoids metadata reloads for label-only option patches. Initial values resolve relative to the bound model node, and request versions prevent older metadata responses from restoring selections after a newer selection, clear, or unmount.

useSubSelectUnion now builds initial and postUpdate base settings through getBaseSelectSettings. Both injected base handler adapters were removed. The shared generated handler forwards the UUID to postLoadHandleModule, and handleBaseChange remains responsible for fetching the warehouse, mapping fields, invoking callbacks, and refreshing area options. Warehouse changes also clear old mapped base values; current load failures reach the existing message container while obsolete failures are ignored.

Six new regressions were added to inboundDeliveryWarehouse.test.tsx. All 50 tests passed across seven files; TypeScript retains 201 existing diagnostics with no new ones. Tests mock HTTP and do not verify a live backend/browser session.

Full file-by-file changes, validation, and backups are recorded in the [warehouse review follow-up](warehouse-area-union-logic-review.md#follow-up-implementation--warehouse-base-selection-2026-12-08) and [implemented fix plan](plan-warehouse-base-select-runtime-fix.md).

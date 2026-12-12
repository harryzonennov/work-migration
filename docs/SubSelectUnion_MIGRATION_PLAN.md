# SubSelectUnion Migration Plan


## Current label contract (synchronized 2026-12-01)

The hook and both controls are implemented. The remaining plan records the migration design; use this section and [the current i18n page flow](NEW_UI_I18N_PAGE_FLOW.md#14-special-case--sub-selection-i18n-regression) for the working caption process.

- `MaterialRegisteredUnitController` gets its root config from `MaterialStockKeepUnitManager`; `WarehouseAndAreaUnionController` uses `WarehouseManager`. Managers register resources on import.
- Constructors translate their templates with `ServiceUtilityHelper.resolveI18nKey` and merge caller labels. Field-meta methods supply literal `labelValue` where appropriate.
- `useSubSelectUnion` assembles fields, wires selection, and applies `includedFieldMetaList` overrides. It does not call `getI18nConfig()` or normalize captions.
- Wrappers pass the effective map and final metadata to `AsyncField`. It calls `ServiceUtilityHelper.resolveFieldMetaLabels(fields, { labelObject })` after the hook's merges, including inline `postFieldMeta`.
- `ServiceEditController` uses the same method with `{ i18nConfig }`. Existing `fieldLabel` is retained; inputs receive the text through `resolvedLabel`/`fieldLabel`.

Literal `labelValue` takes precedence, including empty strings. Caption keys and stored UUID/data fields remain separate choices. The final caption fix lives in the shared renderer/utility, not another translation pass in the hook. Rendered tests and a user runtime check confirmed the handoff.

## 1. What SubSelectUnion Does in Legacy

`SubSelectUnion` (`admin/js/component/template/SubSelectUnion.js`) is the **framework base class**
for all cascade-select union widgets. Every concrete union (`MaterialRegisteredUnit`,
`WarehouseAndAreaUnion`, etc.) mixes it in and only provides business config methods.

### Framework responsibilities (owned by SubSelectUnion)

| Concern | Legacy method | What it does |
|---|---|---|
| Field-meta assembly | `getFieldMetaConfig()` | Concatenates base + sub + sub2/3/4 field-meta lists into one list for AsyncField |
| Cascade trigger | `fnSetBaseModule(baseModel)` | When base select's `postLoadHandleModule` fires: calls `updateSubFieldIns` for each sub level |
| Sub config update | `updateSubFieldIns(oSettings)` | Finds sub SelectField input via `filterInputIns`, calls `input.updateConfig({ settings })` |
| Init settings builder | `processInitSelectConfig()` | Merges child's `getInitBaseSelectConfig()` with framework defaults; wraps `fnSetModel` to also call `fnSetBaseModule` |
| Sub settings builder | `processSubSelectConfig(baseModel)` | Same for each sub level; reads `getSubModuleUpdatedKeyValue(baseModel)` as the new sub key |
| initValue resolution | `processInitSelectConfigCore()` | Reads current key value from content, feeds it as `initValue`; sets `fnSetInitKey` to write it back |
| postUpdate cycle | `postUpdate()` / `initBaseSelectMetaSettings()` | After data load: re-reads content, patches settings on base select, triggers sub-component postUpdate |
| Text-field mode | `getBaseTextFieldName()` / `getSubTextFieldName()` | Resolves whether the select displays by `name` or `id` (SELECT_FIELD_NAME enum), checking prop → config → constants |
| Modal selector | template + `searchBaseBySelector()` | Mounts `<service-model-selector :is="getBaseSelectorType()">` and opens it on demand |
| Modal result | `setToBaseModule(selectResult)` | Receives modal `selectResult`, writes `selectResult.uuid` to base key field, triggers `postUpdate()` |
| MapTo linking | `setValueToFieldMeta()` | When a key field has a `mapTo` field, syncs both simultaneously |
| Input para merging | `processInputParas()` | Merges parent-provided `fieldMetaList` overrides + `includedFieldMetaList` into the base field-meta config |
| Value emit | `emitValueChange()` | `$emit("valueChange", content)` |

### Business responsibilities (owned by each child component)

| Concern | Legacy method in child |
|---|---|
| Which fields to show | `getSelectFieldMetaList()`, `getSubSelectFieldMetaList()`, `getSub2–4SelectFieldMetaList()` |
| Base key field name | `getBaseKeyFieldName()` |
| Sub key field names | `getSubKeyFieldName()`, `getSub2–4KeyFieldName()` |
| Base API config | `getInitBaseSelectConfig()` — url, postLoadUrl, fieldList, keyFieldName |
| Sub API config | `getInitSubSelectConfig(baseModel)`, `getSub2–4SelectConfig(baseModel)` |
| Sub key resolution | `getSubModuleUpdatedKeyValue(baseModel)` — default extracts `getSubKeyFieldName()` from model; MaterialRegisteredUnit overrides for registered-product case |
| Modal component type | `getBaseSelectorType()` — e.g. `'material-sku-select'`; WarehouseAndAreaUnion did NOT override this in the migrated code |
| i18n root | `getI18nConfig()` |
| setToBaseModule override | MaterialRegisteredUnit overrides to unwrap `selectResult.materialStockKeepUnitUIModel.uuid` before calling `postUpdate()` |

### Key textField / fieldKey detail

When a field meta has `fieldKey !== fieldName` (e.g. `fieldName: 'refWarehouseName'`, `fieldKey: 'refWarehouseUUID'`), the Select2 renders display text from `refWarehouseName` but stores the UUID in `refWarehouseUUID`. `filterSelectFieldMeta` searches both `fieldName` and `fieldKey` to handle this. In the new React UI this maps to: the `<SelectField>` form field name is the UUID key field; the display label comes from `textField` in settings.

### SELECT_FIELD_NAME constants

```
SubSelectUnion.SELECT_FIELD_NAME = { NAME: "name", ID: "id" }
```

Each subclass sets `constants.selectFieldName` / `constants.subSelectFieldName` in `data()`:
- MaterialRegisteredUnit: both default to `'name'` (inherits base defaults)
- WarehouseAndAreaUnion: `selectFieldName = 'name'`, `subSelectFieldName = 'id'`

These drive the `textField` resolution in `getBaseTextFieldName()` / `getSubTextFieldName()`.

---

## 2. Current New-UI Gap

### `MaterialRegisteredUnit.tsx`
- **Controller class** — faithfully ports all child methods.
- **React wrapper** — `handleMaterialChange` hand-codes: fetch via `apiGet`, patch `refMaterialSKUId/Name`, patch `refMaterialTemplateUUID`, call `asyncFieldRef.current?.updateConfig` for each of sub/sub2/3/4 unit selects.
- **Gap**: The cascade trigger (`fnSetBaseModule` → `updateSubFieldIns` for all sub levels), sub settings builders, and `postUpdate` are all duplicated inline.

### `WarehouseAndAreaUnion.tsx`
- **Controller class** — faithfully ports all child methods.
- **React wrapper** — `handleWarehouseChange` hand-codes: call `fnSetWarehouseUUID`, fetch warehouse model, call `asyncFieldRef.current?.updateConfig` for area select. `handleAreaChange` separately handles area model load.
- **Gap**: Same cascade framework duplicated inline.

---

## 3. Design: New `useSubSelectUnion` Hook

The React equivalent of `SubSelectUnion` is a **custom hook**. It owns all framework logic
and returns a ready `fieldMetaList` and an `asyncFieldRef` to pass to `<AsyncField>`.

### 3.1 Config interfaces

```ts
// Mirrors getInitBaseSelectConfig() return value
interface BaseSelectApiConfig {
    url:         string;     // lean list endpoint (e.g. 'warehouse/searchLeanModuleListService')
    postLoadUrl: string;     // single-entity load endpoint
    method?:     'post' | 'get';
    fieldList?:  Array<string | { sourceField: string; targetField: string }>;
    keyFieldName: string;    // the UUID key field name
    idField?:    string;     // default 'uuid'
    textField?:  string;     // SELECT_FIELD_NAME.NAME ('name') or ID ('id')
    addEmptyFlag?: boolean;
    requestData?: Record<string, unknown>;
}

// Mirrors getInitSubSelectConfig() return value
interface SubSelectApiConfig {
    url:          string;
    method?:      'post' | 'get';
    requestData:  Record<string, unknown>;   // e.g. { parentNodeUUID: baseModel.uuid }
    fieldList?:   Array<string | { sourceField: string; targetField: string }>;
    keyFieldName: string;
    idField?:     string;
    textField?:   string;
    metaOnly?:    boolean;
}
```

### 3.2 SubSelectUnionConfig interface (what each child implements)

```ts
// Mirrors the abstract methods of SubSelectUnion that subclasses must implement.
interface SubSelectUnionConfig<TBase extends { uuid: string } = { uuid: string }> {
    // --- Field meta (what fields to render) ---
    getSelectFieldMetaList:     ()                     => FieldMeta[];
    getSubSelectFieldMetaList:  (baseModel?: TBase)    => FieldMeta[];
    getSub2SelectFieldMetaList?: (baseModel?: TBase)   => FieldMeta[];
    getSub3SelectFieldMetaList?: (baseModel?: TBase)   => FieldMeta[];
    getSub4SelectFieldMetaList?: (baseModel?: TBase)   => FieldMeta[];

    // --- Key field names ---
    getBaseKeyFieldName:  () => string;
    getSubKeyFieldName:   () => string;
    getSub2KeyFieldName?: () => string;
    getSub3KeyFieldName?: () => string;
    getSub4KeyFieldName?: () => string;

    // --- API configs ---
    getInitBaseSelectConfig:   ()                  => BaseSelectApiConfig;
    getInitSubSelectConfig:    (baseModel?: TBase) => SubSelectApiConfig | undefined;
    getInitSub2SelectConfig?:  (baseModel?: TBase) => SubSelectApiConfig | undefined;
    getInitSub3SelectConfig?:  (baseModel?: TBase) => SubSelectApiConfig | undefined;
    getInitSub4SelectConfig?:  (baseModel?: TBase) => SubSelectApiConfig | undefined;

    // --- Sub key resolution ---
    // Mirrors SubSelectUnion.getSubModuleUpdatedKeyValue.
    // Default: return baseModel.uuid.
    // Override for registered-product case (MaterialRegisteredUnit).
    getSubModuleUpdatedKeyValue?: (baseModel: TBase) => string;

    // --- Post-load field patching ---
    // Called after the base entity is fetched from postLoadUrl.
    // Use to patch extra fields (refMaterialSKUId, refMaterialSKUName, unitPrice, etc.)
    // Mirrors the fnSetModel / fieldList patching in processInitSelectConfig.
    onBaseModelLoaded?: (baseModel: TBase, applyPatch: (patch: Record<string, unknown>) => void) => void;

    // --- Modal selector ---
    // Called when the search modal is triggered (magnifying-glass icon click).
    // Component controls modal open-state; this hook just calls the callback.
    onOpenSelector?: () => void;
}
```

### 3.3 Hook signature

```ts
function useSubSelectUnion<TBase extends { uuid: string }>(
    config: SubSelectUnionConfig<TBase>,
    valueContent: Record<string, unknown>,
    options?: {
        addEmptyFlag?: boolean;
        pageMeta?: Record<string, unknown>;
        fnValueChange?: (patch: Record<string, unknown>) => void;
    }
): {
    fieldMetaList: FieldMeta[];                     // assembled, ready for <AsyncField>
    asyncFieldRef: React.RefObject<AsyncFieldHandle>;
    postUpdate: () => void;  // mirrors SubSelectUnion.postUpdate() — call after page data loads
}
```

### 3.4 Hook internals — full cascade flow

```
useSubSelectUnion
  │
  ├── ASSEMBLY (mirrors getFieldMetaConfig)
  │     fieldMetaList = [
  │       ...config.getSelectFieldMetaList(),
  │       ...config.getSubSelectFieldMetaList(),
  │       ...(config.getSub2SelectFieldMetaList?.() ?? []),
  │       ...(config.getSub3SelectFieldMetaList?.() ?? []),
  │       ...(config.getSub4SelectFieldMetaList?.() ?? []),
  │     ]
  │     Base field's settings.postLoadHandleModule = handleBaseChange (wired by the hook)
  │
  ├── postUpdate() (mirrors initBaseSelectMetaSettings → mergeSelectFieldMetaSettingsCore)
  │     Reads current base key uuid from valueContent
  │     Calls asyncFieldRef.current?.updateConfig({
  │       fieldName: config.getBaseKeyFieldName(),
  │       settings: { ...baseApiConfig, initValue: currentBaseUuid, postLoadHandleModule: handleBaseChange }
  │     })
  │     Then calls asyncFieldRef.current?.postUpdate() to trigger sub-component reload
  │
  └── handleBaseChange(uuid)  (mirrors fnSetBaseModule after processInitSelectConfig wraps it)
        1. Calls options.fnValueChange?.({ [baseKeyField]: uuid })  [immediate key write]
        2. If uuid is empty: update each sub select with empty requestData; return
        3. Fetches base entity: apiGet(config.getInitBaseSelectConfig().postLoadUrl, { uuid })
        4. Applies fieldList patches from getInitBaseSelectConfig().fieldList
        5. Calls config.onBaseModelLoaded?.(baseModel, applyPatch)  [business extra patching]
        6. subUuid = config.getSubModuleUpdatedKeyValue?.(baseModel) ?? baseModel.uuid
        7. For each sub level [sub, sub2, sub3, sub4]:
             subApiConfig = config.getInitSubSelectConfig(baseModel)  [or Sub2/3/4]
             if subApiConfig: asyncFieldRef.current?.updateConfig({
               fieldName: config.getSubKeyFieldName(),
               settings: { ...subApiConfig, requestData: { ...subApiConfig.requestData overridden with subUuid } }
             })
           (mirrors fnSetBaseModule → updateSubFieldIns for each level)
```

---

## 4. Refactoring Plan — File by File

### Step 1: Create `src/components/control/useSubSelectUnion.ts`

New file. Contains:
- `BaseSelectApiConfig`, `SubSelectApiConfig` type interfaces
- `SubSelectUnionConfig<TBase>` interface
- `useSubSelectUnion<TBase>(config, valueContent, options?)` hook

All cascade framework logic lives here. No business logic.

### Step 2: Refactor `MaterialRegisteredUnit.tsx`

**Keep in controller class** (pure business config — unchanged):
- All `getXxxKeyFieldName()`, `getInitXxxSelectConfig()`, `getXxxSelectFieldMetaList()` methods
- `getFieldMetaConfig()` — but split into `getSelectFieldMetaList()` and `getSubSelectFieldMetaList()` etc. so the hook can call them individually
- `hiddenSerialId()`, `hiddenAmount()`, disable computed getters
- `setToBaseModule(selectResult)` — still unwraps `selectResult.materialStockKeepUnitUIModel.uuid`
- Static `standardEditFieldMeta()`

**Remove from React wrapper** (moves to hook):
- `handleMaterialChange` — the entire cascade fetch + sub-update logic
- `asyncFieldRef` creation and management

**Keep in React wrapper** (UI-only):
- `skuModalOpen` state + `<MaterialSKUModal>` render
- `controller.onOpenSelector = () => setSkuModalOpen(true)` wiring
- `useSubSelectUnion(controller, valueContent, { fnValueChange, pageMeta })` call
- Pass `includedFieldMetaList` through hook options; the hook performs the merge

**New in `MaterialRegisteredUnitController`** to implement `SubSelectUnionConfig`:
- `getSelectFieldMetaList()` — extract from current `getFieldMetaConfig()` (the base level fields)
- `getSubSelectFieldMetaList(baseModel?)` — the amount+refUnitUUID pair
- `getSub2SelectFieldMetaList(baseModel?)` — amount2+refUnitUUID2
- `getSub3SelectFieldMetaList(baseModel?)` — amount3+refUnitUUID3
- `getSub4SelectFieldMetaList(baseModel?)` — amount4+refUnitUUID4
- `onBaseModelLoaded(baseModel, applyPatch)` — applies refMaterialSKUId, refMaterialSKUName, packageStandard, unitPrice, unitPriceDisplay, refMaterialTemplateUUID patches

### Step 3: Refactor `WarehouseAndAreaUnion.tsx`

**Keep in controller class** (pure business config — unchanged):
- All existing `getXxxKeyFieldName()`, `getInitXxxSelectConfig()` methods
- `getSelectFieldMetaList()`, `getSubSelectFieldMetaList()`
- Computed label/field-name getters

**Remove from React wrapper** (moves to hook):
- `handleWarehouseChange` + `handleAreaChange` — entire cascade logic
- `asyncFieldRef`
- `useEffect([currentWarehouseUuid])` postUpdate trigger

**Keep in React wrapper** (UI-only):
- `useSubSelectUnion(controller, valueContent, { pageMeta })` call
- Call `postUpdate()` from the hook when `currentWarehouseUuid` changes (same trigger, cleaner)

**New / changed in `WarehouseAndAreaUnionController`** to implement `SubSelectUnionConfig`:
- `getSelectFieldMetaList()` — already exists, unchanged
- `getSubSelectFieldMetaList(baseModel?)` — already exists, unchanged
- `onBaseModelLoaded(warehouseModel, applyPatch)` — calls `props.fnSetWarehouse(warehouseModel)` + patches `comWarehouseIdField`
- `onBaseKeyChange` → handled by the hook calling `fnValueChange`; `fnSetWarehouseUUID/Uuid` called from `onBaseModelLoaded`

---

## 5. File Impact Summary

| File | Change | Net delta |
|---|---|---|
| `src/components/control/useSubSelectUnion.ts` | **CREATE** — full framework hook | +~130 lines |
| `src/components/control/MaterialRegisteredUnit.tsx` | Refactor: remove handleMaterialChange (~80 lines); split getFieldMetaConfig into getSub*FieldMetaList methods (+30); add onBaseModelLoaded; replace asyncFieldRef/handleMaterialChange with hook call | −50 lines net |
| `src/components/control/WarehouseAndAreaUnion.tsx` | Refactor: remove handleWarehouseChange + handleAreaChange (~60 lines); add onBaseModelLoaded; replace with hook call | −50 lines net |

---

## 6. Fidelity Notes

| Legacy behaviour | How it maps in the hook |
|---|---|
| `addEmptyFlag` on each sub config | Passed through `options.addEmptyFlag` |
| `SELECT_FIELD_NAME.NAME` vs `ID` textField | Child sets `textField` in `getInitBaseSelectConfig()`; hook passes through unchanged |
| `getSubModuleUpdatedKeyValue` registered-product override | Hook calls `config.getSubModuleUpdatedKeyValue?.(model) ?? model.uuid` |
| `fieldKey !== fieldName` split (e.g. `fieldName:'refWarehouseName'`, `fieldKey:'refWarehouseUUID'`) | Each child's `getSelectFieldMetaList()` already returns the correct `fieldKey`; hook wires `postLoadHandleModule` on the settings of the field whose `fieldName` or `fieldKey` matches `getBaseKeyFieldName()` |
| `mapTo` field linking | **Not ported** — requires AsyncField-level support not yet built; leave as `// TODO: mapTo` |
| `processInputParas` / `includedFieldMetaList` | The shared hook calls `mergeFieldConfigure` before `AsyncField` resolves the final captions |
| `searchBaseBySelector` / modal | Child provides `onOpenSelector` callback; hook calls it when the magnifying-glass `popupConfigure.postActionMethod` fires (passed through `popupConfigure.postActionMethod: () => config.onOpenSelector?.()` in the base select field meta) |
| `postUpdate` triggered by page data | Hook exposes `postUpdate()`; each wrapper calls it from a `useEffect` on the relevant UUID field, same as today |
| `fnSetInitKey` / auto-init first item | Hook sets `initValue` from `valueContent[keyFieldName]` on each select settings object, which `SelectField` uses to pre-select the stored value on load |


## Implemented follow-up — base selection settings (2026-12-08)

The original migration plan above is historical. The current hook uses one getBaseSelectSettings helper for initial metadata and postUpdate, with postLoadHandleModule pointing to handleBaseChange. The redundant injected base handler adapters were removed; the generated select handler forwards the UUID and the hook owns model loading. The hook also clears old mapped warehouse values on warehouse change and reports only current base-load failures.

SelectField now preserves callbacks when merging partial settings, reconciles newer props, accepts explicitly empty settings, and guards metadata responses after selection, clearing, or unmount. Label-only option updates do not reload metadata. The new rendered callback regression fails against the original source and passes against the fix.

See the [warehouse implementation record](warehouse-area-union-logic-review.md#follow-up-implementation--warehouse-base-selection-2026-12-08) for the three changed files and validation: 50 tests passed, no new TypeScript diagnostics, and applied-file hashes matched the tested artifacts.

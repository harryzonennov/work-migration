# RefControl Migration Plan — WarehouseAndAreaUnion & MaterialRegisteredUnit

## Background

The legacy Vue architecture uses three layers in `admin/js/component/template/`:

| File | Lines | Role |
|---|---|---|
| `SubSelectUnion.js` | 1022 | Base mixin: cascading-select orchestration, field-meta building, init/postUpdate lifecycle |
| `WarehouseAndAreaUnion.js` | 333 | Extends SubSelectUnion: warehouse + warehouse-area cascading selects |
| `MaterialRegisteredUnit.js` | 537 | Extends SubSelectUnion: material SKU select + up to 4 unit selects + serial-ID mode |

In the new React stack, `AsyncField.tsx` renders a `RefControl` component for any `fieldMeta` entry that has a `refControl:` key. `RefControl.tsx` dispatches by `controlId` to the concrete component. Both concrete components are currently TODO stubs.

**Key architecture difference from legacy:** In legacy, `vm.$refs.refWarehouse.postUpdate(oSettings)` was called externally by the parent page after data loaded. In the new stack, `RefControl` receives no `ref` forwarding from `AsyncField` — `postUpdate` does not propagate into it. The components must self-initialize via `useEffect` on `parentContent` change.

**Callers:** `RefControlIds.WarehouseAndAreaUnion` is used by `QualityInspectOrderEditController` (confirmed wired). `RefControlIds.MaterialRegisteredUnit` is needed by 13+ item controllers — all currently use direct field declarations as a workaround. `MaterialRegisteredUnit.standardEditFieldMeta()` is called by 13 legacy manager files.

---

## Files to Create / Modify

| Action | Path |
|---|---|
| Create | `src/types/control/SubSelectTypes.ts` |
| Create | `src/components/control/WarehouseAndAreaUnion.tsx` |
| Create | `src/components/control/MaterialRegisteredUnit.tsx` |
| Modify | `src/components/control/RefControl.tsx` |

No hook abstraction (`useSubSelectUnion`) is planned. The two concrete components are different enough that a shared hook would add indirection without simplifying either. Each component implements its own cascading-select state directly with `useState` + `useEffect`.

---

## Phase A — Types (`src/types/control/SubSelectTypes.ts`)

Single file, no logic. Define the shared types used by both concrete components and `RefControl`.

```ts
export interface HelpConfigureItem {
    helpKey: string;   // i18n key for the tooltip label
    fieldKey: string;  // field name the tooltip attaches to
}

export interface SubSelectOption {
    value: string;     // UUID
    label: string;     // display text (id or name depending on component)
}
```

---

## Phase B — `WarehouseAndAreaUnion.tsx`

### Props

Port every `props:` entry from the legacy component faithfully. Key props:

| Prop | Type | Default | Notes |
|---|---|---|---|
| `valueContent` | `Record<string, unknown>` | required | The document sub-model (e.g. `qualityInspectOrderUIModel`) passed as `parentContent` from `AsyncField` → `RefControl` |
| `labelObject` | `Record<string, string>` | `{}` | i18n label map from `AsyncField` |
| `disabledFlag` | `boolean \| string` | `false` | `'disableNotInInit'` string is pre-resolved to `boolean` before `RefControl` passes it down |
| `helpConfigureList` | `HelpConfigureItem[]` | `[]` | From `paras.helpConfigureListWarehouse` in controller |
| `addEmptyFlag` | `boolean` | `false` | Legacy: adds empty first option |
| `hideWarehouseId` | `boolean \| string` | `false` | Hides the warehouse ID display field |
| `hideWarehouseName` | `boolean \| string` | `false` | |
| `hideArea` | `boolean \| string` | `false` | Hides entire area section |
| `hideAreaId` | `boolean \| string` | `false` | |
| `hideAreaName` | `boolean \| string` | `false` | |
| `warehouseUidField` | `string` | `'refWarehouseUUID'` | Override for the UUID field name |
| `warehouseAreaUidField` | `string` | `'refWarehouseAreaUUID'` | |
| `warehouseIdField` | `string` | `'refWarehouseId'` | |
| `warehouseNameField` | `string` | `'refWarehouseName'` | |
| `warehouseAreaIdField` | `string` | `'refWarehouseAreaId'` | |
| `warehouseAreaNameField` | `string` | `'refWarehouseAreaName'` | |
| `fnSetWarehouseUUID` | `(uuid: string) => void` | `undefined` | Called after warehouse select changes |
| `fnSetWarehouseAreaUUID` | `(uuid: string) => void` | `undefined` | Called after area select changes |
| `fnSetWarehouse` | `(model: unknown) => void` | `undefined` | Called with full warehouse model after post-load |
| `fnSetWarehouseArea` | `(model: unknown) => void` | `undefined` | Called with full area model after post-load |
| `labelWarehouseName` | `string` | `undefined` | Override label text |
| `labelWarehouseId` | `string` | `undefined` | |
| `labelWarehouseAreaId` | `string` | `undefined` | |
| `labelWarehouseAreaName` | `string` | `undefined` | |

### State

```ts
const [warehouseOptions, setWarehouseOptions] = useState<SubSelectOption[]>([]);
const [areaOptions, setAreaOptions]           = useState<SubSelectOption[]>([]);
const [loadingWarehouse, setLoadingWarehouse] = useState(false);
const [loadingArea, setLoadingArea]           = useState(false);
```

### Derived values (replace Vue `computed:`)

```ts
const warehouseUid   = valueContent?.[warehouseUidField ?? 'refWarehouseUUID'] as string | undefined;
const warehouseAreaUid = valueContent?.[warehouseAreaUidField ?? 'refWarehouseAreaUUID'] as string | undefined;
const isDisabled     = disabledFlag === true || disabledFlag === 'true';
const comHideAreaId  = checkTrue(hideArea) || checkTrue(hideAreaId);
const comHideAreaName = checkTrue(hideArea) || checkTrue(hideAreaName);
```

### Init lifecycle — replaces `SubSelectUnion.initLoad` + `postUpdate`

```ts
// Load warehouse options on mount
useEffect(() => {
    setLoadingWarehouse(true);
    api.post('warehouse/searchLeanModuleList', {})
        .then(data => setWarehouseOptions(toOptions(data, 'uuid', 'id')))
        .finally(() => setLoadingWarehouse(false));
}, []);

// When parentContent already has a warehouseUUID (edit mode), load area options
useEffect(() => {
    if (!warehouseUid) { setAreaOptions([]); return; }
    setLoadingArea(true);
    api.post('warehouseArea/searchLeanModuleList', { parentNodeUUID: warehouseUid })
        .then(data => setAreaOptions(toOptions(data, 'uuid', 'id')))
        .finally(() => setLoadingArea(false));
}, [warehouseUid]);
```

### Warehouse select onChange — replaces `SubSelectUnion.fnSetBaseModule`

```ts
const handleWarehouseChange = async (uuid: string) => {
    fnSetWarehouseUUID?.(uuid);
    // Post-load: fetch full model and hydrate id/name fields
    const model = await api.get(`warehouse/loadModule?uuid=${uuid}`);
    const idField = warehouseIdField ?? 'refWarehouseId';
    // Mutate via callback (legacy: vm.$set)
    // The parent controller's fnSetWarehouseUUID already updated the UUID.
    // Hydrate derived display fields if callers provide fnSetWarehouse:
    fnSetWarehouse?.(model);
    // Trigger area reload (warehouseUid derived value will change → area useEffect fires)
};
```

### Area select onChange

```ts
const handleAreaChange = async (uuid: string) => {
    fnSetWarehouseAreaUUID?.(uuid);
    const model = await api.get(`warehouseArea/loadModule?uuid=${uuid}`);
    fnSetWarehouseArea?.(model);
};
```

### Render

Two Ant Design `<Select>` components plus optional read-only `<Input>` display fields, wrapped in a `<Form.Item>` row. Labels resolved via `labelObject` props or fallback to the field name key.

```tsx
<>
    <Form.Item label={resolvedWarehouseLabel}>
        <Select
            value={warehouseUid}
            options={warehouseOptions}
            disabled={isDisabled}
            loading={loadingWarehouse}
            onChange={handleWarehouseChange}
            allowClear
        />
    </Form.Item>
    {!checkTrue(hideWarehouseId) && (
        <Form.Item label={resolvedWarehouseIdLabel}>
            <Input readOnly value={valueContent?.[warehouseIdField ?? 'refWarehouseId'] as string} />
        </Form.Item>
    )}
    {!checkTrue(hideArea) && (
        <Form.Item label={resolvedAreaLabel}>
            <Select
                value={warehouseAreaUid}
                options={areaOptions}
                disabled={isDisabled || !warehouseUid}
                loading={loadingArea}
                onChange={handleAreaChange}
                allowClear
            />
        </Form.Item>
    )}
    {!comHideAreaId && (
        <Form.Item label={resolvedAreaIdLabel}>
            <Input readOnly value={valueContent?.[warehouseAreaIdField ?? 'refWarehouseAreaId'] as string} />
        </Form.Item>
    )}
</>
```

### API URLs

| Legacy `.html` | New REST path |
|---|---|
| `../warehouse/searchLeanModuleListService.html` | `warehouse/searchLeanModuleList` (POST) |
| `../warehouse/loadModuleEditService.html?uuid=` | `warehouse/loadModule` (GET, `?uuid=`) |
| `../warehouseArea/searchLeanModuleListService.html` | `warehouseArea/searchLeanModuleList` (POST, `{ parentNodeUUID }`) |
| `../warehouseArea/loadModuleEditService.html?uuid=` | `warehouseArea/loadModule` (GET, `?uuid=`) |

---

## Phase C — `MaterialRegisteredUnit.tsx`

More complex than Warehouse due to: serial-ID mode, 4 unit selects, field-meta system, `standardEditFieldMeta` static export.

### Props (key additions over WarehouseAndAreaUnion)

| Prop | Type | Notes |
|---|---|---|
| `disableMaterial` | `boolean \| string` | Disables the material select only |
| `disableAmount` | `boolean \| string` | Disables the amount field |
| `disableAmount2/3/4` | `boolean \| string` | Disables secondary amount fields |
| `disableOtherAttr` | `boolean \| string` | Disables all non-amount fields |
| `labelAmount2/3/4` | `string \| object` | When non-empty, shows the corresponding secondary amount field |
| `refUnitUid` | `string` | Pre-selects a specific unit UUID on init |
| `requiredFlag` | `boolean \| string` | Makes material field required |
| `fnValueChange` | `(content: unknown) => void` | Called after any value change |
| `includedFieldMetaList` | `Array<{ fieldMetaList: FieldMetaItem[] }>` | Injected by controller (e.g. `standardEditFieldMeta`) |

### Serial-ID mode

The component has two display modes driven by `valueContent.serialId`:

- **Serial mode** (`serialId` is truthy): shows a read-only serial ID display + registered-product popup button. Material is not selectable (already locked to a serial).
- **Template mode** (`serialId` is falsy): shows the material SKU `<Select>` for picking.

```ts
const isSerialMode = !!(valueContent?.serialId);
const baseKeyField = isSerialMode ? 'refMaterialSKUUUID' : 'refMaterialTemplateUUID';
```

### State

```ts
const [materialOptions, setMaterialOptions] = useState<SubSelectOption[]>([]);
const [unitOptions,     setUnitOptions]     = useState<SubSelectOption[]>([]);
const [unit2Options,    setUnit2Options]    = useState<SubSelectOption[]>([]);
const [unit3Options,    setUnit3Options]    = useState<SubSelectOption[]>([]);
const [unit4Options,    setUnit4Options]    = useState<SubSelectOption[]>([]);
const [loadingMaterial, setLoadingMaterial] = useState(false);
```

### Init lifecycle

```ts
// Load material options on mount (template mode only)
useEffect(() => {
    if (isSerialMode) return;
    setLoadingMaterial(true);
    api.post('materialStockKeepUnit/searchLeanModuleList', {})
        .then(data => setMaterialOptions(toOptions(data, 'uuid', 'name')))
        .finally(() => setLoadingMaterial(false));
}, [isSerialMode]);

// When parentContent already has a material UUID (edit mode), load all unit options
const materialUuid = valueContent?.[baseKeyField] as string | undefined;
useEffect(() => {
    if (!materialUuid) { resetAllUnitOptions(); return; }
    loadAllUnitOptions(materialUuid);
}, [materialUuid]);
```

### Material select onChange — replaces `SubSelectUnion.fnSetBaseModule`

```ts
const handleMaterialChange = async (uuid: string) => {
    const model = await api.get(`materialStockKeepUnit/loadModule?uuid=${uuid}`);
    const sku = model.materialStockKeepUnitUIModel;
    // Field mappings from legacy fieldList:
    fnValueChange?.({ packageStandard: sku.packageStandard });
    fnValueChange?.({ refMaterialSKUId: sku.id });
    fnValueChange?.({ refMaterialTemplateUUID: sku.uuid });
    fnValueChange?.({ unitPrice: sku.purchasePrice });
    // Reload all unit options
    loadAllUnitOptions(getSubModuleUpdatedKeyValue(sku));
};

const getSubModuleUpdatedKeyValue = (sku: any): string => {
    // Legacy override: if sku.refMaterialSKUUUID !== sku.uuid → use refMaterialSKUUUID
    if (sku?.refMaterialSKUUUID !== sku?.uuid) return sku.refMaterialSKUUUID;
    return sku?.uuid ?? '';
};
```

### Unit options loading

All four unit selects use the same endpoint with the same key:
```ts
const loadAllUnitOptions = async (skuUuid: string) => {
    const data = await api.post('materialStockKeepUnit/loadMaterialSKUUnitList', { baseUUID: skuUuid });
    const options = toOptions(data, 'uuid', 'id');
    setUnitOptions(options);
    setUnit2Options(options);   // same pool, controller decides which to show via labelAmount2
    setUnit3Options(options);
    setUnit4Options(options);
};
```

### `standardEditFieldMeta` static export

This is called by 13 legacy manager files as `MaterialRegisteredUnit.standardEditFieldMeta()`. Port as a named export:

```ts
export const MaterialRegisteredUnitStandardFieldMeta = {
    fieldMetaList: [
        { fieldName: 'serialId' },
        { fieldName: 'refMaterialSKUName', required: true,
          updatePrice: { fieldName: 'refMaterialSKUUUID' } },
        { fieldName: 'amount',
          updatePrice: { fieldName: 'amount' },
          validType: { defType: 'POSITIVE' } },
        { fieldName: 'refUnitUUID',
          updatePrice: { fieldName: 'refUnitUUID' },
          required: true },
    ]
};
```

All new UI item controllers (migrated from the 13 legacy manager callers) must replace direct field declarations with:
```ts
includedFieldMetaList: [MaterialRegisteredUnitStandardFieldMeta],
```

### Render

Three sections:
1. **Material selection row**: `<Select>` (template mode) or read-only serial display (serial mode)
2. **Amount row**: `amount` input + unit `<Select>` (primary, always shown when `labelObject.amount` set)
3. **Secondary amount rows** (amount2/3/4): shown only when `labelAmount2/3/4` is non-empty

### API URLs

| Legacy `.html` | New REST path |
|---|---|
| `../materialStockKeepUnit/searchLeanModuleListService.html` | `materialStockKeepUnit/searchLeanModuleList` (POST) |
| `../materialStockKeepUnit/loadModuleEditService.html?uuid=` | `materialStockKeepUnit/loadModule` (GET, `?uuid=`) |
| `../materialStockKeepUnit/loadMaterialSKUUnitListService.html` | `materialStockKeepUnit/loadMaterialSKUUnitList` (POST, `{ baseUUID }`) |

---

## Phase D — Update `RefControl.tsx`

Remove the two `declare const` stubs, add real imports, swap the two TODO `<div>` stubs:

```ts
// Remove:
declare const WarehouseAndAreaUnion: any;
declare const MaterialRegisteredUnit: any;

// Add:
import { WarehouseAndAreaUnion } from './WarehouseAndAreaUnion';
import { MaterialRegisteredUnit } from './MaterialRegisteredUnit';
```

Update render:
```tsx
{checkMaterialRegisterProd && paras && (
    <MaterialRegisteredUnit
        valueContent={parentContent ?? {}}
        labelObject={labelObject as Record<string, string> ?? {}}
        disabledFlag={disabledFlag(paras) as boolean}
        pageMeta={pageMeta}
        parentMapMeta={parentMapMeta}
        {...(paras as any)}
    />
)}
{checkWarehouseAndAreaUnion && paras && (
    <WarehouseAndAreaUnion
        valueContent={parentContent ?? {}}
        labelObject={labelObject as Record<string, string> ?? {}}
        disabledFlag={disabledFlag(paras) as boolean}
        pageMeta={pageMeta}
        parentMapMeta={parentMapMeta}
        {...(paras as any)}
    />
)}
```

Note: `paras` is spread last so caller-supplied `fnSetWarehouseUUID`, `fnSetWarehouseAreaUUID`, `helpConfigureListWarehouse` etc. override defaults.
`paras.helpConfigureListWarehouse` from the controller maps to the `helpConfigureList` prop name used in `WarehouseAndAreaUnion` — the component must accept **both** names (via prop alias or by normalising in the body).

---

## Phase E — Caller updates (MaterialRegisteredUnit)

The 13 item controllers that currently use direct field declarations must be updated to use `RefControlIds.MaterialRegisteredUnit` + `MaterialRegisteredUnitStandardFieldMeta`. Example change in a controller's `getDefaultPageMeta` item section:

```ts
// Before (current workaround):
{ fieldName: 'refMaterialSKUId',  labelKey: 'materialId',   colWidth: 'md' },
{ fieldName: 'refMaterialSKUName', labelKey: 'materialName', colWidth: 'lg' },
{ fieldName: 'serialId',          colWidth: 'md' },
{ fieldName: 'packageStandard',   colWidth: 'md' },

// After:
{
    fieldName: RefControlIds.MaterialRegisteredUnit,
    refControl: {
        id: RefControlIds.MaterialRegisteredUnit,
        paras: {
            ref: 'materialUnit',
            disabledFlag: 'disableNotInInit',
            includedFieldMetaList: [MaterialRegisteredUnitStandardFieldMeta],
        }
    },
    inputClass: 'col-md-10',
},
```

This Phase E work is **separate** from phases A–D and should be done per-controller as each page is being actively worked on, not as a bulk sweep.

---

## Migration tool updates

Add to `convertEditorPageMetaToTypeScript` in `EditorControllerMigrator.java`:

- `MaterialRegisteredUnit.standardEditFieldMeta()` → `MaterialRegisteredUnitStandardFieldMeta`
- Add `RULE_MATERIAL_REGISTERED_UNIT_META` to `ImportRegistry` (appends `import { MaterialRegisteredUnitStandardFieldMeta } from '@/components/control/MaterialRegisteredUnit'`)

---

## Implementation order

| Phase | Description | Effort |
|---|---|---|
| A | `SubSelectTypes.ts` — types only | Small |
| B | `WarehouseAndAreaUnion.tsx` — 2 cascading selects | Medium |
| D (partial) | Wire `WarehouseAndAreaUnion` into `RefControl.tsx` | Small |
| Verify | Test with `QualityInspectOrderEditController` (already fully wired) | |
| C | `MaterialRegisteredUnit.tsx` — serial mode + 4 unit selects | Large |
| D (final) | Wire `MaterialRegisteredUnit` into `RefControl.tsx` | Small |
| E | Update item controllers per-page (ongoing) | Per controller |

---

## Open decisions

1. **`helpConfigureListWarehouse` prop name**: Controller passes `paras.helpConfigureListWarehouse` (the exact legacy data key). `WarehouseAndAreaUnion` should accept it under this name (not require callers to rename to `helpConfigureList`). Accept both in props for forward compatibility.

2. **`disabledFlag` string resolution**: `RefControl` receives `'disableNotInInit'` as a string from `paras`. The `disabledFlag(paras)` helper in `RefControl.tsx` (line 57) already reads `p['disabledFlag']` raw — it does not resolve the string. The concrete components receive it as a string. For now: treat any non-empty string other than `'false'` as `true` inside the component. A future improvement would have the parent resolved boolean passed in.

3. **`onValueChange` vs callback props**: `WarehouseAndAreaUnion` does not use a single `onValueChange(content)` callback — it uses four separate callbacks (`fnSetWarehouseUUID`, `fnSetWarehouseAreaUUID`, `fnSetWarehouse`, `fnSetWarehouseArea`). There is no need to wire up a unified `onValueChange` in `RefControl` — the component calls the individual callbacks directly from `paras`.

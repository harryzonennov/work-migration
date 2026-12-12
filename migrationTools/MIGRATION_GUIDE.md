# UI Resource Migration Guide

This guide walks through migrating a legacy document module to IntelligentUI using the migration tools in this folder.

---

## Step 1 — Copy Service UI Model types

Manually copy the Service UI Model interface(s) from the corresponding legacy `***Content.ts` file in `src/types/`.

- Source reference: `src/types/logistics/InquiryContent.ts` (for `MODEL_CAT_DOCUMENT`)
- Create `src/types/{groupId}/{TargetEntity}Content.ts`
- Rename all type names: `InquiryServiceUIModel` → `{TargetEntity}ServiceUIModel`, `InquiryUIModel` → `{TargetEntity}UIModel`, item types accordingly
- Keep field names identical to the legacy source — do not add or remove fields at this step

---

## Step 2 — Run the migration tools to generate code resources

Edit `MigrationEntrance.java` (lines `rootNodeInstId`, `itemNodeInstId`, `subItemNodeInstId`, `groupId`, `modelCategory`):

```java
String rootNodeInstId    = "inboundDelivery";            // camelCase target entity name
String itemNodeInstId    = "inboundItem";                // camelCase item entity name, or null if no items
String subItemNodeInstId = null;                         // optional 3rd-level sub-item, or null if not needed
String groupId           = "logistics";                  // target module folder name
// modelCategory options:
//   MODEL_CAT_DOCUMENT       — full document with item list (e.g. Inquiry, PurchaseContract)
//   MODEL_CAT_DUMMY_DOCUMENT — simple document without item list (e.g. Material)
//   MODEL_CAT_SER_ENTITY     — service entity without doc workflow (e.g. StandardMaterialUnit)
```

Then run from the `migrationTools` directory:

```bash
./run.sh
```

Supply both legacyUIProjectUrl and legacyRootNodeListControllerUrl in CopierParams.
PageModuleCopier invokes ListControllerMigrator after copying the template, including
for an existing list controller. It replaces the complete getDefaultPageMeta return
object from legacy, including every EMBEDLIST fieldMetaList entry in its original
order. Column label keys, field keys, icons, and static/dynamic document popover
settings are preserved; pixel minWidth values become numeric width values and the
UUID sentinel becomes hidden. Section cleanup preserves properties inside field
metadata, and DocumentManagerFactory/RefControlIds imports are injected when needed.
An explicitly configured missing legacy source, missing legacy page metadata, or
unpatchable target page metadata now fails the migration instead of silently leaving
template columns. With no legacy URLs supplied, the tool still skips legacy migration;
the copied template alone does not establish field parity.

For an existing customized page, review the generated result before applying a full
controller migration: it replaces search and page metadata too. A targeted table
field migration preserves existing search fixes.

This generates the following files (skipping any that already exist):

| Generated file | Purpose |
|---|---|
| `src/pages/{groupId}/{entity}/{Entity}ListPage.tsx` | List page shell |
| `src/pages/{groupId}/{entity}/{Entity}ListController.tsx` | List controller class |
| `src/pages/{groupId}/{entity}/use{Entity}ListController.ts` | List controller hook |
| `src/pages/{groupId}/{entity}/{Entity}EditPage.tsx` | Edit page shell |
| `src/pages/{groupId}/{entity}/{Entity}EditController.tsx` | Edit controller class |
| `src/pages/{groupId}/{entity}/use{Entity}EditController.ts` | Edit controller hook |
| `src/pages/{groupId}/{entity}/{Item}Panel.tsx` | Item sub-panel (if itemNodeInstId set) |
| `src/pages/{groupId}/{entity}/{Item}Controller.tsx` | Item controller class (if itemNodeInstId set) |
| `src/pages/{groupId}/{entity}/use{Item}Controller.ts` | Item controller hook (if itemNodeInstId set) |
| `src/services/{groupId}/{Entity}Manager.ts` | Service manager |
| `src/i18n/locales/en/{groupId}/{Entity}.json` | English i18n labels |
| `src/i18n/locales/zh/{groupId}/{Entity}.json` | Chinese i18n labels |

**When `subItemNodeInstId` is set**, the following four additional files are also generated (using the item-tier files as the template):

| Generated file | Purpose |
|---|---|
| `src/pages/{groupId}/{entity}/{SubItem}Controller.tsx` | Sub-item controller class |
| `src/pages/{groupId}/{entity}/{SubItem}Panel.tsx` | Sub-item quick-edit panel |
| `src/pages/{groupId}/{entity}/{SubItem}EditPage.tsx` | Sub-item full-page editor |
| `src/pages/{groupId}/{entity}/use{SubItem}Controller.ts` | Sub-item controller hook |

The service manager also gains `getI18nSubItemConfig()`, `getSubItemNodeInstId()`, `getSubItemNodeSubPath()`, `getDefaultDocumentSubItemEditorPage()`, and `getDocSubItemPopoverContent()`.

The migrator also reads the legacy `{Item}Control.js` and `{SubItem}Control.js` mixin files (where `getDefaultPageMeta` lives for item-tier controllers) and patches `getDefaultPageMeta()` plus appends custom methods into the generated item and sub-item controller files.

---

## Step 3 — Update edit page sections and fields

Open `{Entity}EditController.tsx` and update:

- Tab/section names to match the target entity's legacy editor (`***Editor.js` → `getDefaultPageMeta()`)
- Field definitions inside each section: field keys, field types, validation rules
- Reference the target entity's `***Content.ts` UIModel fields for the correct field names

For document item editors using `RefControlIds.MaterialRegisteredUnit`, keep quantity
and unit selection inside that control. Do not add standalone `amount` or
`refUnitName` entries to the editor's section `fieldMetaList`: Material Control
already renders `amount` with its `refUnitUUID` selector. Keep
`MaterialRegisteredUnitStandardFieldMeta` and any control-specific overrides.
This applies to both full item pages and quick-edit panels using the controller.

`PageModuleCopier` uses `InquiryMaterialItemController.tsx` as the document item
template, so that template must also remain free of these duplicate fields.
`EditorControllerMigrator` converts supplied legacy page metadata without dedicated
generation of either field, and `ServiceManagerCopier` skips legacy
`getItemControlConfig`. Review any explicitly inlined legacy editor fields for the
same duplicates. Model properties, list/popover quantity columns, and Material
Control's own field metadata remain valid.

Item status must also follow the legacy control's backend metadata configuration:
use a disabled select with `settings.getMetaDataUrl` and
`settings.iconArray: EntityManager.getStatusIconArray()`, as on the document root.
Do not copy hardcoded numeric status options or local status labels. Declare the
current backend endpoint on the item controller and use `this.getStatusURL`;
omit legacy `../` prefixes and `.html` suffixes. Verify the actual backend mapping:
the current logistics modules use `getStatusMap`, except Quality Inspection, which
uses `qualityInspectOrder/getStatus`. The Inquiry item template supplies this setup
for new document modules; review the endpoint when adapting a different module.
The service-manager generator defaults to legacy-shaped `getStatusMap` URLs, so
its generated `getStatusURL()` must not be assumed to match the current backend.

---

## Step 4 — Update search content in the List controller

Open `{Entity}ListController.tsx` and update `getDefaultPageMeta()` / search form:

- Search field keys and labels to match the target entity's legacy list (`***List.js`)
- Default search parameter values
- Date range fields, status dropdowns, and any entity-specific filters

---

## Step 5 — Update table column definitions in the List controller

In the same `{Entity}ListController.tsx`, update `getTableConfig()`:

- Column keys, titles, and widths to match the target entity
- Render functions for status tags, date formatting, amounts, etc.
- `rowKey` accessor — ensure it points to the correct UIModel UUID field

---

## Step 6 — Update status and action code configuration

If the target entity has a document workflow, update in `{Entity}EditController.tsx` or the manager:

- Status constants (`INITIAL`, `SUBMITTED`, `APPROVED`, etc.) — verify which statuses apply
- `getActionCodeMatrix()` / action button visibility rules — compare with the legacy `getDefaultPageMeta()` `actionCodeHeader` array
- Any custom status label or colour overrides in `{Entity}Manager.ts`

---

## Step 7 — Check for special methods in each controller

Review each generated controller against its legacy counterpart:

- Open the legacy `***List.js` / `***Editor.js` and scan for methods beyond the standard mixin
- Any method not present in the reference template (`Inquiry*`) will have been dropped — re-add them manually
- Common examples: custom `loadData` hooks, cross-document selection callbacks, computed totals, special save/submit overrides
- Use `// TODO: legacy <methodName>` stubs if the full implementation is deferred

---

## Step 8 — Wire sub-item panel (3rd-level only)

When `subItemNodeInstId` was set, one manual step remains after the tools run.

The generated `{Item}Panel.tsx` is a plain token-substituted copy; it does not yet pass the
`renderSubItemPanel` prop that enables the EMBEDLIST section inside it to resolve the sub-panel.

Open `{Item}Panel.tsx` and add the prop:

```tsx
// Before:
<EditPanel<...ItemServiceUIModel> ref={ref} config={config} {...props} />

// After:
const subItemPanelRef = useRef<...SubItemPanelHandle>(null);
...
<EditPanel<...ItemServiceUIModel>
  ref={ref}
  config={config}
  renderSubItemPanel={<...SubItemPanel ref={subItemPanelRef} />}
  {...props}
/>
```

Also open `{Item}EditPage.tsx` (the full-page editor) and add `PanelRegistryProvider` + the sub-item panel slot — mirror the pattern in `DocumentEditPage.tsx`.

The `refItemName` value to use is declared in the item controller's `getDefaultPageMeta()` EMBEDLIST section (e.g. `refItemName: 'inspectPropertyItemPanel'`).

# InboundDeliveryList search configuration migration plan

Restore the legacy search tabs, fields, group order, and input behavior in the React InboundDeliveryList page.

Implementation applied on 2026-12-04. All 31 focused UI tests and four backend tests passed. Changed backend classes compiled with Java 17; the frontend adds no TypeScript diagnostics to the existing failing baseline. See [implementation results](inbound-delivery-search-migration-results.md) for changes and validation limits.

## Source of truth

- Legacy page: `/Users/I043125/work/ThorSalesDistributionUI/admin/js/supplyChain/InboundDeliveryList.js`, especially `searchContent` and `getDefaultPageMeta().sectionMetaList[0]`.
- Legacy shared tab builder: `/Users/I043125/work/ThorSalesDistributionUI/admin/js/component/basicElements/ServiceUiController.js`, lines 1059–1511.
- New page: `/Users/I043125/work2/IntelligentUI/src/pages/logistics/inboundDelivery/InboundDeliveryListController.tsx`, especially lines 98–119.
- New shared builder: `IntelligentUI/src/controllers/ServiceListController.ts`, `extendDocSearchTabFieldMeta`.
- Backend contract: `IntelligentPlatform/src/main/java/com/company/IntelligentPlatform/logistics/dto/InboundDeliverySearchModel.java` and `logistics/service/InboundDeliverySearchProxy.java`.

The warehouse search model already exists in the new controller, but no tab renders it. The shared React builder already supports `headerPostTabMeta`; no new tab-building abstraction is needed.

## Confirmed differences

| Area | Current new UI | Required legacy configuration |
| --- | --- | --- |
| Basic fields | ID, name, status, priority, planned execution date range | ID, name, status, priority only |
| Warehouse tab | Absent | Warehouse/area union, related-document type, related-document ID |
| Party groups | `purchaseFromSupplier`, `purchaseToOrg` | `soldToCustomer`, `soldFromOrg`, `purchaseFromSupplier`, `purchaseToOrg`, `productionOrg`, in that order |
| Document-flow groups | `prevProfDoc`, `nextDoc`, `nextProfDoc` | `prevDoc`, `prevProfDoc`, `nextDoc`, `reservedByDoc`, in that order |
| Action groups | `submittedBy`, `approvedBy`, `inProcessBy` | `approvedBy`, `deliveryDoneBy`, in that order |
| Create/update fields | Shared template | Same field paths and ranges already present |
| Material fields | Shared template | Same four textarea fields already present |
| Search-model groups | Includes extra `nextProfDoc` | Match legacy groups; remove `nextProfDoc` |

The backend search model declares the legacy party, flow, action, material, and warehouse groups. It does not declare `nextProfDoc`, `submittedBy`, or `inProcessBy`. The current action metadata also lacks corresponding initial search-model objects.

## Target tabs and fields

Keep this exact tab order:

1. `basicSection`: `headerModel.id`, `.name`, `.status`, `.priorityCode`. Status and priority remain selects with an empty option.
2. `refWarehouseSection`: warehouse name select, warehouse ID display, warehouse area ID select, warehouse area name display, related-document type select, related-document ID input.
3. `createUpdateSection`: creator name/ID, creation time range, last updater name/ID, last update time range, under `createdUpdateModel`.
4. `docInvolvePartySection`: each of the five legacy party groups supplies `.id`, `.name`, `.telephone`.
5. `docFlowSection`: each of the four legacy flow groups supplies `.targetDocType`, `.targetDocId`, `.targetDocName`. Type remains a select with an empty option.
6. `docActionSection`: each of the two legacy action groups supplies `.executedByUserName`, `.executedByUserId`, and an execution-time range writing `.executionTimeLow`/`.executionTimeHigh`.
7. `itemMaterialSection`: `itemMaterialSKU.refMaterialSKUId`, `.refMaterialSKUName`, `.serialId`, `.packageStandard`, retaining textarea and collapse behavior.

## Implementation sequence

### 1. Restore page-specific metadata

In `InboundDeliveryListController.tsx`:

- Replace the three group arrays with the legacy arrays in the comparison table.
- Remove the `planExecutionDate` entry from `headerPostMetaList`; legacy has no date extension in this tab.
- Add `readonly getDocumentTypeMapURL = 'inboundDelivery/getDocumentTypeMap'`. The backend editor controller already exposes this endpoint.
- Insert a one-element `headerPostTabMeta` array with `tabId` and `titleLabelKey` set to `refWarehouseSection`. The React options type expects an array, while legacy passed a single object.
- Use `RefControlIds.WarehouseAndAreaUnion` for the composite control and the existing document-type formatter for the related-document select. Keep `addEmptyFlag: true`.
- Remove the extra `nextProfDoc` object from `searchContent`; keep the other legacy groups initialized by their existing factories.
- Restore the search section's title/help metadata (`advancedSearchCondition`, `inboundDelivery.inboundDeliverySection`) and target table association using the supported React section metadata.

Result-table columns and create actions are outside this search-configuration change.

### 2. Bind the warehouse union to the search model

Use the existing warehouse/area component and endpoints. The request must contain a nested `refWarehouse` object with these keys:

```text
refWarehouseUUID
refWarehouseId
refWarehouseName
refWarehouseAreaUUID
refWarehouseAreaId
refWarehouseAreaName
```

Two legacy settings need deliberate adaptation:

- `valueContent: 'searchModel'` is a legacy runtime reference. The React controller exposes `searchContent`, and `RefControl` resolves values against the supplied content. Resolve the actual `refWarehouse` sub-object; do not pass an unresolved string to the union.
- Legacy sets `warehouseNameField` to `refWarehouse.refWarehouseId`. Use the warehouse-name key for name data, preserving the intended warehouse selector and separate ID display.

Prefer local field keys relative to `valueContent: 'refWarehouse'`, with the form prefix explicitly set to `refWarehouse` for the union. Keep the two related-document fields outside that prefix. Verify both object resolution and ProForm name paths before choosing the final metadata arrangement.

The current `useSubSelectUnion.applyPatch` wraps programmatic updates using the document manager's root UI-model path. Search data lives under `refWarehouse`, rather than `inboundDeliveryUIModel`; a narrow explicit form-path option may be required in `WarehouseAndAreaUnion`/`RefControl`/`useSubSelectUnion`. Preserve existing callers' defaults and pass the search prefix explicitly. Ensure UUID, ID, and name updates reach both the live search model and ProForm; `setFieldsValue` alone must not be assumed to trigger the page's `onValuesChange`.

Verify initial metadata loading, dependent area loading, switching warehouses, and clearing. `AsyncField` currently cascades reset through registered child refs, while `RefControl` is not registered as a field handle. If the new union fails reset, add the necessary handle forwarding or explicitly reset this page's form, search objects, and dependent select state. Reset must clear hidden UUIDs as well as visible fields.

### 3. Resolve the related-document request contract

User confirmed that both sets of fields must follow the legacy configuration. Keep flat `prevProfDocType` and `prevProfDocId` in the warehouse tab, and keep the independent nested `prevProfDoc.targetDocType`/`.targetDocId`/`.targetDocName` group in the document-flow tab. Preserve their labels, locations, and separate bindings; do not merge or substitute either group. No further business confirmation is needed for this choice.

Static inspection found neither flat property in `InboundDeliverySearchModel` nor its superclass `SEUIComModel`. The separate `prevProfDoc` flow group is declared, but it is a distinct group of filters also rendered in the document-flow tab.

Before finalizing submission, trace the search request parser and generated field configurations to determine whether the legacy flat keys are consumed dynamically. Then:

- Initialize and retain the flat request keys in either case. If dynamic support exists, use it.
- If it does not, trace the legacy backend's model/join semantics and add explicit backend search properties and field mappings that preserve them. Verify filtering with known records.

Do not silently map these controls onto `prevProfDoc.targetDocType`/`.targetDocId`: that would couple two separately rendered filter groups without establishing that their semantics match. Endpoint availability does not prove search-property support. This contract check is a required implementation step, not a reason to omit the fields.

### 4. Restore labels and help

`AsyncSearchSection` currently labels tabs using a fixed tab-ID map and ignores custom `titleLabelKey`. Add support for resolving a custom tab title from the page label object, retaining existing common tab translations as fallback.

Add or restore the missing inbound-delivery keys in both locale files:

- `refWarehouseSection`: Warehouse information / 仓库信息.
- `prevProfDocType`: Related document type / 关联凭证类型.
- `prevProfDocId`: Related document ID / 关联凭证编号.

Use existing warehouse field labels from common/warehouse resources where available. Verify every restored party, flow, and action label in both languages; those groups already have shared translation resources. Preserve available help metadata and use the project's existing React icon equivalents.

## Validation and completion criteria

- Compare generated tab order and field paths against the legacy inventory above, including date-range low/high keys and widget types.
- Add focused regression coverage for the substantive risks: nested warehouse updates and reset, independently submitted related-document filters, and custom tab-title resolution. Run the project's relevant existing checks and TypeScript validation.
- In the browser, inspect all seven tabs in English and Chinese, including labels, field order, textarea expansion, and date ranges.
- Capture search requests after choosing warehouse/area, changing warehouse, using each restored group, and resetting from another tab. Check the submitted nested values and absence of stale UUIDs or unsupported extra groups.
- Verify backend results using known records for warehouse, area, related-document reference, party, flow, and delivery-completion action filters. No filter may merely appear in the UI while being ignored by the backend.
- If shared union or tab-rendering code changes, smoke-test an existing warehouse editor and another document list to verify default bindings and tab labels.

The implementation matches the legacy field inventory and order, with automated coverage for submission, dependent warehouse/area selection, date ranges, translations, and reset. Live browser/backend/database integration remains unverified; rebuild/restart the backend before checking the added header-reference filters against real records.

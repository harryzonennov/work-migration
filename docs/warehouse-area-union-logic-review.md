# WarehouseAndAreaUnion custom logic review

Reviewed: 2026-12-06

Migration status: implemented on 2026-12-06. The review findings below describe the pre-migration implementation; the implementation plan and results appear at the end.

Scope: `../work2/IntelligentUI/src/components/control/WarehouseAndAreaUnion.tsx`, lines 320–359, compared with `MaterialRegisteredUnit`, `useSubSelectUnion`, `SelectField`, the select handler utilities, and the legacy Vue implementation. Line references describe the source at review time.

## Conclusion

The behavior is needed today, but the component-specific implementation should be replaced by shared configuration and selection handling. The block cannot safely be deleted with the hook as currently implemented. Some patching is genuinely duplicated; selected-area model loading, field mapping, callbacks, and stale-response protection are missing from the hook's wiring.

Follow-up clarification: React's `SelectField` and `ServiceUtilityHelper` already implement a generic `postLoadUrl` fetch-and-map path. The gap is that `useSubSelectUnion` does not forward the necessary sub-select configuration. Restore that path and fix its React integration rather than introducing a second fetch engine in the hook.

## What the hook already covers

| Responsibility in the custom block | Current shared coverage |
| --- | --- |
| Notify `fnValueChange` and update the nested form | Covered for hook-managed changes |
| Mutate `valueContent` directly | The hook relies on `fnValueChange` to mutate the model |
| Store the selected area UUID | The default `SelectField` handler can do this |
| Clear the previous area ID/name on area change | No shared area-change handling |
| Load the selected area model | Not covered |
| Map area ID/name into sibling fields | Not covered |
| Invoke area UUID/model callbacks | Not covered |
| Reject stale area responses after another selection, warehouse change, or clear | Not covered |

`useSubSelectUnion.ts:196` configures sub-select option loading using the search URL, parent UUID, option fields, and initial selection. It does not consume the sub-config's `fieldList` or wire a selected-area model-load handler. `SubSelectApiConfig` also lacks `postLoadUrl`.

Therefore, the area-name mapping declared in `WarehouseAndAreaUnion.tsx:213` is unused by the hook. Removing the custom handler would allow the area UUID and displayed option label to update, while stored area ID/name could remain empty or stale and area callbacks would stop firing.

## Why MaterialRegisteredUnit works without this block

The unit configs in `MaterialRegisteredUnit.tsx:331` use `metaOnly: true`. Their requirements are to load options and store unit UUIDs; they do not require a selected unit model to populate sibling fields. Material model hydration uses the hook's supported base-select flow.

Successful unit selection therefore does not demonstrate that the hook supports the warehouse area's richer selection behavior.

## Legacy evidence

The legacy `../work/ThorSalesDistributionUI/admin/js/component/template/WarehouseAndAreaUnion.js:216` declared area `postLoadUrl`, `fieldList`, `fnSetKey`, and `fnSetModel`. Its shared `SubSelectUnion.js:500` forwarded the full processed sub-select configuration. The separate `mergeSelectFieldMetaSettingsCore` method at line 924 converts `fnSetModel` into `postLoadHandleModule`, but the inspected sub-update path does not call that method. Declared callbacks therefore must not be assumed to have been invoked on this path.

The custom React handler compensates for missing shared support in the migration. Its behavior is suitable for a shared abstraction, with warehouse-specific endpoints, mappings, and callbacks supplied through configuration.

## Actual duplication

1. **Double form writes.** The hook's patch function (`useSubSelectUnion.ts:254`) calls the wrapper's `fnValueChange`, which invokes the custom `applyPatch` and writes through `setFieldsValue`. The hook then performs another `setFieldsValue` call itself.
2. **Double warehouse ID patches.** The base `fieldList` already maps to the dynamically configured warehouse ID field correctly. The extra patch in `WarehouseAndAreaUnion.tsx:285` is redundant.

The wrapper's direct model mutation is not automatically redundant: the hook currently delegates model mutation to `fnValueChange`. A refactor must preserve model updates when consumers omit that callback.

## Recommended refactor

- Restore optional `postLoadUrl`, field mapping, and callback configuration forwarding for every sub-select level. Reuse and harden the generic `SelectField`/utility post-load path.
- Declare the area load endpoint and both ID/name mappings in the warehouse sub-select config.
- Keep warehouse-specific business callbacks in the controller.
- Use one shared patch function for model mutation, parent notification, and nested form updates.
- Remove the custom area handler and redundant warehouse ID patch after the shared behavior is implemented and verified.

Preserve the area stale-response checks. The hook's existing request version protects warehouse requests only; it does not protect an area request from a later area selection, warehouse change, or clear.

## Validation

Command run in `../work2/IntelligentUI`:

```sh
./node_modules/.bin/vitest run test/components/inboundDeliveryWarehouse.test.tsx
```

Result: all four tests passed, including nested warehouse/area selection, clearing, and rejection of an older warehouse response. These tests verify the current implementation; they do not demonstrate that the custom handler can be removed. They do not explicitly test competing area requests.

Future refactor validation should cover area selection and clearing, nested form/model synchronization, configured field names and callbacks, competing area responses, and pending area requests during warehouse changes or clear operations.

The initial review did not change source files. The subsequently authorized migration is recorded below.

## Follow-up: how legacy sub-select postLoadUrl actually works

### Configuration and event flow

1. `WarehouseAndAreaUnion.js:216` returns the area config. The search URL uses `parentNodeUUID` and POST; `postLoadUrl` is `WarehouseManager.constants.loadWarehouseAreaURL`, defined as `../warehouseArea/loadModule.html` in `WarehouseManager.js:144`. The field mapping copies the loaded area's `name` into the configured area-name field.
2. `SubSelectUnion.js:626` calls `getInitSubSelectConfig(baseModule)` and then `processInitSelectConfigCore`. This enriches the existing object with key/init settings; it preserves `postLoadUrl` and `fieldList`. The sub2/sub3/sub4 processors use the same core.
3. After the warehouse model loads, `fnSetBaseModule` at line 475 calls `updateSubFieldIns`. That method forwards the entire processed object to the area field's `updateConfig`, adding `getMetaDataUrl = url`. It also updates a mapped input when present.
4. `Select2Field.updateConfig` in `component/basicElements/AsyncControlElement.js:767` stores those settings, calls `initSelectConfigure`, and schedules option-list loading.
5. `initSelectConfigure` at line 593 passes `postLoadUrl`, `uuidField`, `fieldList`, `postSubModule`, and `postLoadHandleModule` into `ServiceUtilityHelper.initSelectConfig`, with the field's default key setter.
6. `ServiceHttpRequestHelper.js:2096` chooses the generic post-load handler when a URL exists and binds it to `select2:select`.
7. `genDefSelect2SelectHandler` at line 2905 stores the selected UUID, builds `loadModule.html?uuid=<selected-area-uuid>`, checks for an empty selection, and requests the selected model. Its callback takes `oData.content` (or the raw response) and calls `setSelect2ModelValue`.
8. `setSelect2ModelValue` at line 2999 iterates `fieldList`, applies each mapping through Vue's reactive field setter, and invokes `postLoadHandleModule` when supplied.

Option-list loading and selected-model loading are separate operations. The union configures them; the generic select field and utility perform them.

### Important details verified in the source

- **GET for model loading:** Legacy `Select2Field.initSelectConfigure` does not forward the option search's `method` or `requestData` to the post-load handler. The selected-model request therefore defaults to GET and does not reuse the warehouse filter. React currently forwards both to its handler, so blindly forwarding more config would change that behavior.
- **Key mapping:** Legacy passes `uuidField` and a bound default key setter. React's `SelectField` passes `fieldName`, but only passes `uuidField`/`keyField` when explicitly configured. Its generic post-load handler resolves the key from `uuidField` or `keyField`, so this connection must also be restored.
- **Callbacks:** The legacy sub-update path preserves `fnSetKey` and `fnSetModel`, but the field consumes `setKeyHandler` and `postLoadHandleModule`. The probe confirmed the declared callbacks are not invoked on this path. The base initialization path explicitly converts `fnSetModel`; the sub-update path does not. Preserve the current React component's callback behavior explicitly when refactoring.
- **Response shape:** Legacy `warehouseArea/loadModule` returns the entity in the response `content`. Current custom React code calls `warehouseArea/loadModuleEditService`, which returns a service UI module and may require unwrapping `warehouseAreaUIModel`. The generic mapper supports an explicit `postSubModule`; it does not perform the custom handler's UUID-based wrapper search.
- **Endpoint semantics:** The backend's `WarehouseAreaEditorController.java:112` routes `loadModule` through view authorization; `loadModuleEditService` at line 119 routes through edit authorization. They are distinct operations, not merely alternative URL spellings.
- **Stored area ID:** Legacy renders an area-ID select keyed by area UUID and only maps `name` from the loaded model. The React component uses a UUID-named select and explicitly stores both ID and name. Preserve the current stored fields rather than assuming the legacy name-only mapping is sufficient.
- **Stale responses:** The inspected legacy handler has no request-version or current-parent guard. A slower response can overwrite the name for a more recent selection. This must be fixed in shared handling before removing the current custom guard.

### Why a declaration alone does not fix React

`SubSelectApiConfig` lacks `postLoadUrl`, and `updateSubSelects` explicitly builds a subset of settings instead of forwarding the full config. It drops `fieldList` as well. Even if the URL were added to the controller at runtime, the hook would still discard it.

Also, the current area field has an explicit `settings.handler`. `buildInitSelectHandler` gives that handler precedence over the generic post-load path. Adding a URL while leaving the custom handler installed would continue using the custom handler.

The correct direction is to declare the endpoint in `getInitSubSelectConfig`, extend the shared config contract and forwarding, wire the key and callbacks, synchronize mapped fields with ProForm, and protect asynchronous responses in the shared path. Then remove the component-specific handler.

The existing backend supports `warehouseArea/loadModule`, matching the legacy selected-entity endpoint. Keeping `loadModuleEditService` instead requires deliberate response unwrapping and retains its different authorization semantics.

### Follow-up verification

An isolated Node probe loaded the actual legacy union, warehouse config, select field, and helper functions. Vue binding, DOM events, and HTTP were stubbed; no backend calls were made. Assertions passed for full config forwarding, immediate UUID updates, selected-model requests, name mapping, default GET behavior, replacement of UUIDs in repeated request URLs, the callback wiring gap, and stale-response overwrites.

Probe command: `node /private/tmp/warehouse-area-legacy-probe.cjs`. This is source-level behavioral verification, not a browser or backend integration test.

## Implementation plan

1. Extend the sub-select contract with optional model-load URL/request settings, model path, and key/model callbacks. Keep metadata-only unit selects on their existing path.
2. Give the union one shared patch function that mutates its content, notifies its consumer, and updates the correctly nested form once. Forward model-loading settings both on initial rendering and dependent option reloads, including inline sub2–sub4 fields.
3. Reuse the generic select utility for model loading and field mapping. Separate option-search request settings from model-load settings, resolve the selected key reliably, and support batched patches. Keep response guards alive across field rerenders and invalidate them on parent changes, clearing, and unmount.
4. Declare `warehouseArea/loadModule` and ID/name mappings in the warehouse config, preserve both callback-name aliases, and remove its custom area request/patch logic and duplicate warehouse ID patch.
5. Verify nested rendering, model/form patches, callback delivery, configured field names, metadata-only compatibility, sub2–sub4 forwarding, competing requests, warehouse changes, clearing, and unmount. Run focused existing regressions and TypeScript checks; document any pre-existing failures separately.

The implementation is prepared and tested in an isolated temporary copy before applying changes to `../work2/IntelligentUI`. That project is outside this session's writable roots, so applying the reviewed changes requires filesystem escalation. Existing uncommitted changes will be preserved.

## Implementation results

Completed the plan and applied six files to `../work2/IntelligentUI`, after filesystem approval and checks that all original files still matched the staging baseline. Existing uncommitted changes were preserved. The applied files exactly match the tested temporary copy.

- `src/components/control/useSubSelectUnion.ts`: added optional sub-model load settings and key/model callbacks; wired initial and updated sub-select settings, including inline sub2–sub4 fields; centralized model notification and nested form patches; added parent-request guards and shared dependent clearing. Modal selection also uses the shared patch function.
- `src/components/control/SelectField.tsx`: forwards shared post-load settings and keeps the request version alive across handler rebuilds, clearing, and unmount.
- `src/services/ServiceUtilityHelper.ts`: reuses the generic model-loading path with independent model request settings, reliable empty/key handling, immutable request URLs, guarded responses, and batched mapped-field patches. Existing callers without a shared patch callback retain the legacy field-setter path.
- `src/components/control/WarehouseAndAreaUnion.tsx`: declares `postLoadUrl: 'warehouseArea/loadModule'`, maps both ID and name, and supplies UUID/model business callbacks. Removed the custom area handler, its request-version state, its form-patching wrapper, and the redundant warehouse ID patch.
- `test/components/inboundDeliveryWarehouse.test.tsx`: validates the shared GET endpoint and rendered area-name update in the existing nested warehouse integration test.
- `test/components/subSelectPostLoad.test.tsx`: adds coverage for callbacks, configured keys, nested patches, empty selections and reselection, stale responses across rerenders, warehouse changes, union clearing, unmount, current load failures, inline sub2–sub4 settings, nested response mapping, explicit POST load data, and metadata-only material unit selection.

The warehouse area option search remains POST with `parentNodeUUID`. Selected-area loading uses GET against the legacy entity endpoint, which uses view authorization and returns the entity in `content`.

### Validation results

```sh
./node_modules/.bin/vitest run \
  test/components/subSelectPostLoad.test.tsx \
  test/components/inboundDeliveryWarehouse.test.tsx \
  test/components/asyncFieldLabels.test.tsx \
  test/controllers/inboundDeliverySearch.test.ts \
  test/controllers/convertLegacyField.test.ts \
  test/services/i18nConfig.test.ts
```

- All 40 tests passed across six files. These checks use mocked HTTP and include actual React/ProForm rendering; they do not exercise a live backend or browser session.
- `tsc --noEmit --pretty false`: 201 pre-existing diagnostics before and after the migration; no new diagnostics after normalizing project paths and changed line numbers. The repository-wide TypeScript check remains failing for existing issues.
- Applied-file hashes match the tested copy.
- Scoped `git diff --check` passed.

Reviewable artifacts: [migration patch](../outputs/2026-12-06_warehouse-area-shared-migration/migration.patch), [file manifest](../outputs/2026-12-06_warehouse-area-shared-migration/manifest.json), and [regression log](../outputs/2026-12-06_warehouse-area-shared-migration/regression-tests.log).

## Follow-up implementation — warehouse base selection (2026-12-08)

Fixed the warehouse selection path that could store the UUID while leaving warehouse ID/name and dependent area fields unhydrated. The earlier migration results above remain a record of the December 6 implementation.

### Confirmed cause and handler correction

SelectField.updateConfig merged partial settings against absInput.meta.settings. That internal state could be empty while the working model-load callback existed only in fieldMeta.settings. An options-only update then installed settings containing only options, shadowing postLoadHandleModule. Subsequent selection used the key-only fallback in buildInitSelectHandler. A new rendered regression against the unchanged original source confirmed this: choosing warehouse-1 stored the UUID but invoked the configured model-load callback zero times.

The injected base handler adapter was redundant. When an explicit handler exists, buildInitSelectHandler skips both its generated post-load branch and its key-only fallback; the adapter itself called handleBaseChange. Removing the adapter restores the existing generated callback route, but preserving live settings is also necessary to fix the reproduced failure.

### Applied code changes

| File in IntelligentUI | Change |
| --- | --- |
| src/components/control/useSubSelectUnion.ts | Added getBaseSelectSettings for both initial rendering and postUpdate; removed both injected base handler adapters. Kept postLoadHandleModule pointing to handleBaseChange, which owns the warehouse fetch. Warehouse changes now clear previous mapped warehouse values alongside dependent area values. Current base-load failures reach the existing message container; obsolete failures are ignored. |
| src/components/control/SelectField.tsx | Partial updates now merge against synchronous effective settings, preserving prop callbacks and consecutive updates before React flushes. Changed props replace their corresponding settings while unrelated imperative patches remain. Explicit empty, false, and undefined settings are accepted. Options-only patches no longer reload metadata. Initial values resolve relative to the bound model node. Metadata request versions reject older responses after selection, clear, or unmount; clear removes cached initial values. |
| test/components/inboundDeliveryWarehouse.test.tsx | Added six regressions for callback preservation, stale metadata after selection/clear, actual empty warehouse dropdown selection and reselection, refreshed callbacks and consecutive settings updates, explicit handler removal, configured keys, and current/obsolete base-load failures. |

The resulting base flow is SelectField selection → generated select handler → postLoadHandleModule(selected UUID) → handleBaseChange → warehouse/loadModuleEditService → warehouse ID/name patches and callbacks → area option reload with parentNodeUUID. The base select does not also configure postLoadUrl, because that would change the callback argument from UUID to loaded model and duplicate fetching.

### Validation and artifacts

All 50 tests passed across seven files: inboundDeliveryWarehouse, subSelectPostLoad, subSelectUnionHandle, asyncFieldLabels, inboundDeliverySearch, convertLegacyField, and i18nConfig. TypeScript retained the same 201 existing diagnostics, with no new diagnostics after line-number normalization. Applied-file hashes match the tested copies and scoped git diff --check passed. HTTP is mocked; a live backend/browser session was not exercised.

See the [fix plan and implementation results](plan-warehouse-base-select-runtime-fix.md), [applied patch](../outputs/2026-12-08_warehouse-base-select-runtime-fix/fix.patch), [file manifest](../outputs/2026-12-08_warehouse-base-select-runtime-fix/manifest.json), and [validation record](../outputs/2026-12-08_warehouse-base-select-runtime-fix/validation.txt). Original and updated copies of all three files are retained beside these artifacts.

## Follow-up implementation — warehouse ID missing on other list pages (2026-12-10)

### Reported behavior and difference between pages

Selecting a warehouse in the search area populated the warehouse model, but `refWarehouseId` remained blank on OutboundDeliveryList and WarehouseStoreList. InboundDeliveryList displayed the ID correctly.

The warehouse control configuration was equivalent on all three pages: `valueContent: 'refWarehouse'`, `parentContentPath: 'refWarehouse'`, and `addEmptyFlag: true`. The difference was the connection to the page's ProForm:

| Before this fix | InboundDeliveryList | OutboundDeliveryList / WarehouseStoreList |
| --- | --- | --- |
| Controller owns a `formRef` | Yes, declared in InboundDeliveryListController | No; ServiceListController did not provide one |
| Page connects that reference to AsyncListPage | Explicit `formRef={controller.formRef}` | Only `pageMeta` was passed |
| Warehouse model receives ID/name | Yes | Yes |
| ProForm receives the mapped values | Yes | No; the optional form-reference call did nothing |

`useSubSelectUnion.applyPatch` first calls `Object.assign(valueContent, patch)` and then calls `pageMeta.parentController.formRef.current.setFieldsValue(formPatch)` through optional chaining. The first operation updated the search model, which explained the correct backend/model values in the console. The second operation could not reach the form on the other two pages. ProForm maintains its own field values, so mutating the model alone did not refresh the displayed ID.

The affected form path is `refWarehouse.refWarehouseId`. The existing mapping from the loaded warehouse's `id` to `refWarehouseId` was already correct.

### Applied changes

Paths below are relative to `/Users/I043125/work2/IntelligentUI`.

| File | Change |
| --- | --- |
| `src/controllers/ServiceListController.ts` | Added a stable `formRef` to the shared list controller, making it available to every list-controller subclass. |
| `src/components/page/AsyncListPage.tsx` | Resolves the form reference as `props.formRef ?? parentController?.formRef` and forwards it to AsyncPage, which supplies it to ProForm. Explicitly supplied references keep priority. |
| `src/pages/logistics/inboundDelivery/InboundDeliveryListController.tsx` | Removed its duplicate form-reference declaration and unused ProFormInstance import. Its reset behavior and existing page binding now use the inherited reference. |
| `test/components/listWarehouseForm.test.tsx` | Added rendered regressions through the three actual page components and their controllers, plus a check that an explicit form reference retains priority. |

OutboundDeliveryListPage and WarehouseStoreListPage now work through the shared setup without individual page changes. After selection, the union's existing patch updates both the search model and the visible form field. Warehouse reselection and clearing use the same connection. This change required no backend endpoint or warehouse field-mapping changes.

### Verification

- **Reproduction before the fix:** the new tests passed for InboundDelivery and the explicit-reference case. OutboundDelivery and WarehouseStore failed to display `WH-1` even after their backing models contained that ID, reproducing the reported symptom.
- **After the fix:** all four new tests passed. They cover visible IDs and form-store values after selection/reselection/clear, dependent area-option requests, preserved header data, and explicit-reference priority. The tests render the actual page/form/control chain; unrelated tabs and table requests are omitted and HTTP/metadata responses are mocked.
- **Related tests:** 35 passed and one failed across six suites: `listWarehouseForm`, `inboundDeliveryWarehouse`, `subSelectPostLoad`, `subSelectUnionHandle`, `inboundDeliverySearch`, and `sharedListLabels`.
- **Existing failure:** `inboundDeliverySearch.test.ts:92` accesses `tabs[1].fieldMetaList[2]`, but the warehouse tab contains only the union descriptor. The identical failure was reproduced with the original production files. It is unrelated to the form-reference fix.
- **TypeScript:** the same 202 pre-existing diagnostics remain after line-number normalization; no new diagnostics, including in the new test.
- **Application checks:** applied files were checked against their prepared SHA-256 hashes; scoped UI whitespace checks passed. No live browser/backend verification was performed.

Reviewable artifacts: [applied patch](../outputs/2026-12-10_warehouse-list-form-ref/fix.patch), [manifest](../outputs/2026-12-10_warehouse-list-form-ref/manifest.json), and [validation record](../outputs/2026-12-10_warehouse-list-form-ref/validation.txt). Original/updated copies and test/type-check logs are retained in the same directory.

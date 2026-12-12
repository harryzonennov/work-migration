# Warehouse base-select runtime fix plan

Reviewed: 2026-12-08. Scope: the current working files in `/Users/I043125/work2/IntelligentUI`. Implemented on 2026-12-08. The original investigation and plan are retained below; implementation results follow at the end.

## Findings

The reported symptom is that choosing a warehouse updates its UUID but does not hydrate the warehouse ID/name or refresh the dependent area fields. The proposed explanation needs one correction:

- `ServiceUtilityHelper.ts:1410–1426` gives an explicit `handler` precedence. If it exists, both the generated post-load handler at line 1414 and the key-only fallback at lines 1416–1423 are skipped.
- `useSubSelectUnion.ts:436–439` and `485–488` inject an event adapter that explicitly calls `handleBaseChange(selectedUuid)`. WarehouseAndAreaUnion always enables this through `clearDependentFieldsOnChange: true`. The adapter itself should therefore trigger warehouse loading.
- If execution reaches the key-only fallback for the warehouse field, the settings received at that invocation have neither a handler nor a callable `postLoadHandleModule`, and have no post-load URL. Confirm the field identity and live settings before attributing this to the injected adapter. Other selects also use this shared builder.

The intended existing flow is:

```text
SelectField onChange / initial selection
  -> buildInitSelectHandler
  -> explicit event adapter
  -> handleBaseChange(uuid)
  -> GET warehouse/loadModuleEditService?uuid=...
  -> unwrap warehouseUIModel
  -> map warehouse ID/name and call onBaseModelLoaded
  -> update area settings with parentNodeUUID
```

Without an explicit adapter, the generated handler can also support the existing hook: when no postLoadUrl is configured, `genDefSelect2SelectHandler` calls `postLoadHandleModule` with the selected UUID. Merely attaching the base postLoadUrl would change this callback to receive a model, which is incompatible with `handleBaseChange(uuid)` and could cause a second fetch.

Two concrete settings/lifecycle weaknesses deserve coverage:

1. `SelectField.getSelectSettings()` always prefers `pendingMetaRef.current.settings` once an imperative update has populated it. That ref is not reconciled when fieldMeta props subsequently change, so it can shadow newer handlers, init values, and request settings. This is a plausible source of stale runtime settings, but has not been established as the cause of the reported session.
2. `SelectField.updateConfig()` uses `extendObject` with its default `withEmpty: false`. Explicit `undefined`, empty strings, and false values cannot replace older settings. This makes removal of an old handler and clearing of an old initValue unreliable. The utility is used widely; change the local select settings merge rather than its global defaults.

`handleBaseChange` also catches load/mapping/callback exceptions without reporting them. A failed request can therefore look like a handler that never ran. Warehouse ID and area name displays are declared independently in field metadata; failed hydration leaves their values empty. If “post fields” means an inline postFieldMeta layout, reproduce that separately before changing render logic.

## Implementation sequence

1. **Reproduce through the actual warehouse select.** Start with an empty warehouse and loaded options, choose a warehouse through ProFormSelect, and record the field key, settings revision, resolved handler category, and entry to handleBaseChange. Inspect initial render, postUpdate, and rerender after an imperative update. Keep diagnostics temporary and avoid logging whole models or controllers. Check failed requests and callback exceptions as well as handler selection.
2. **Use one base-selection wiring helper.** Assemble identical base settings for initial field metadata and postUpdate. Prefer the existing generated UUID-callback path: remove the hook-generated event adapter from both locations, retain postLoadHandleModule: handleBaseChange, and leave the base postLoadUrl owned by the hook. Preserve deliberate consumer custom handlers and the shared utility's custom-handler precedence. Clearing dependent values remains in handleBaseChange and must work independently of handler wiring.
3. **Make live settings follow updates predictably.** Reconcile SelectField's pending settings with new props; merge imperative changes against the latest effective settings rather than a captured state object. Preserve unrelated imperative patches when props are rebuilt. Apply explicitly supplied empty values locally so old initValue and generated handlers can be cleared. Cover pending settings followed by newer props and updates before React flushes.
4. **Report current base-load failures.** Route exceptions through the existing ServiceExceptionHelper message-container path, guarded by the request version. Retain stale-response protection and verify that the model and nested form update together through applyPatch. Clear the previous warehouse's mapped ID/name when changing warehouse, so a failure cannot leave a new UUID paired with old warehouse details.
5. **Verify hydration and cascade in the rendered form.** A selected warehouse must populate configured ID/name fields, call warehouse callbacks, and reload area options with its UUID. Check visible field values as well as valueContent. Retain the area entity-load flow and its independent request settings.

## Acceptance checks

- Empty initial warehouse, then a real dropdown selection: base loading occurs and the warehouse ID display and area option filter update.
- Existing warehouse on initial load and explicit postUpdate: the same hydration completes.
- An imperative settings update followed by new props: the latest callback and initValue are used.
- Warehouse A changes to B: dependent area values clear immediately; a late A warehouse/area response cannot overwrite B.
- Clear and reselect: UUID, mapped fields, form values, and dependent values clear without restoring an old initValue.
- Custom warehouse field names and nested search form paths: correct model and rendered fields are updated; unrelated header fields are preserved.
- Current load failure: the user sees the existing error UI and no obsolete warehouse ID/name remains.
- MaterialRegisteredUnit and metadata-only unit selects retain their existing behavior. Deliberate custom select handlers retain precedence.

Extend `test/components/inboundDeliveryWarehouse.test.tsx` with actual warehouse dropdown selection after settings updates. Its current warehouse-change test invokes postLoadHandleModule directly; the rendered integration test starts with a preselected warehouse and selects an area. These do not cover the reported empty-to-warehouse selection. Keep `subSelectPostLoad.test.tsx` and `subSelectUnionHandle.test.tsx` as regression coverage, and add focused settings-lifecycle checks only where necessary.

## Investigation validation

Ran the current existing tests in IntelligentUI:

```sh
./node_modules/.bin/vitest run test/components/inboundDeliveryWarehouse.test.tsx test/components/subSelectPostLoad.test.tsx test/components/subSelectUnionHandle.test.tsx
```

All 17 tests across three files passed. HTTP is mocked; this does not verify the reported browser session or live backend.

The runtime root cause remains unconfirmed until the actual event/settings path is reproduced. The plan avoids changing shared handler precedence based only on the reported line numbers.

## Implementation results — 2026-12-08

Applied changes to three files in IntelligentUI:

- SelectField.tsx now merges partial updates against synchronous effective settings, retains prop callbacks, reconciles changed props without discarding unrelated imperative patches, and accepts explicitly empty settings. Options-only updates do not reload metadata. Initial values resolve relative to the bound model node rather than its prefixed form path. Request versions prevent older metadata responses from restoring a key after selection, clear, or unmount; clear removes cached init values.
- useSubSelectUnion.ts uses one base-settings helper for initial rendering and postUpdate. Removed both injected base handler adapters; selection uses the existing generated UUID callback. Warehouse changes clear previous mapped base values as well as dependent values, and current base-load failures use the existing message container. Obsolete failures are ignored.
- inboundDeliveryWarehouse.test.tsx adds six regressions covering actual empty-dropdown selection, reselection, clearing, refreshed callbacks, consecutive partial updates, explicit handler removal, stale metadata responses, custom field keys, and current/obsolete load failures.

Confirmed the root-cause mechanism against the unchanged original SelectField: after an options-only update, choosing warehouse-1 stores the key but invokes the prop model-load callback zero times. The new callback-preservation regression fails there and passes against the fix. The injected adapter was redundant; merging partial updates against empty internal state could shadow the real callback.

Validation: all 50 tests passed across seven files (warehouse integration, shared post-loading, union handles, field labels, inbound search, legacy field conversion, and i18n config). TypeScript retains exactly 201 existing diagnostics with no new diagnostics after normalizing source line numbers. Tests mock HTTP; a live backend/browser session was not exercised. Applied-file hashes match the tested artifacts.

Review and backups: [patch](../outputs/2026-12-08_warehouse-base-select-runtime-fix/fix.patch), [manifest](../outputs/2026-12-08_warehouse-base-select-runtime-fix/manifest.json), [validation](../outputs/2026-12-08_warehouse-base-select-runtime-fix/validation.txt). Original and updated copies of the three files are stored beside these artifacts.

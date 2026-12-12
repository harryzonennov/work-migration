# InboundDeliveryList search migration results

Implemented on 2026-12-04 in work2/IntelligentUI and work2/IntelligentPlatform. Existing uncommitted edits were preserved by validating source snapshots before applying the changes.

## Changes

- Restored the seven legacy tabs in their original order, including the warehouse/area tab and its separate related-document type/ID fields.
- Restored the five party groups, four document-flow groups, and approval/delivery-completion action groups. Removed the extra planned-execution-date search field and nextProfDoc search model.
- Kept flat prevProfDocType/prevProfDocId independent from the nested prevProfDoc item-flow filters.
- Added backend support for flat header-reference filters. Type filters the delivery's prevProfDocType; related ID resolves tenant-scoped document UUIDs and filters the delivery's prevProfDocUUID. An ID can be searched with or without a type, and a lookup with no matches retains a condition returning no deliveries.
- Added warehouse tab and related-document translations in English and Chinese. Resolved restored field labels, including the action-node namespace alias, and enabled custom tab-title labels.
- Bound the warehouse union to the nested refWarehouse search/form object. Warehouse and area selection now hydrate UUID, ID, and name; changing or clearing a warehouse clears dependent area values. Older asynchronous responses cannot replace the latest selection.
- Preserved dependent select callbacks and empty-option settings across reloads. Forwarded warehouse field handles so metadata loading/reset reaches the composite control.
- Added date/time range rendering for legacy datetime metadata with low/high fields. The range submits two date strings and clears both, without creating a synthetic request field.
- Reset clears all search groups, hidden keys, date ranges, and values from tabs that have not mounted yet, while retaining live nested model references.

Result-table columns and create actions were outside the search-configuration scope.

## Verification

- 31 UI tests passed across the new inbound-delivery tests and relevant existing field-label, i18n, and legacy-field-conversion tests.
- Four backend tests passed using the real request JSON parser and mocked persistence. Coverage includes independent header/item-flow values, tenant-scoped related-ID lookup, no-match behavior, and ID-only searches.
- Both changed backend production classes compiled with Java 17 against existing project classes and packaged dependencies.
- TypeScript diagnostics were compared with the unchanged source baseline: no new diagnostics. The full project type check still fails on existing errors.
- Every applied repository file was checked against the tested staged content; checksums match. Both repositories passed diff whitespace checks for the changed files.

Tests ran in an isolated writable copy. Maven's offline dependency-classpath command could not resolve its plugin from the configured repositories, so backend compilation and JUnit execution used the application's packaged dependencies and cached test libraries.

Live browser/backend/database integration was not run. Backend source changes require a rebuild/restart before real-record validation. No commit was created.

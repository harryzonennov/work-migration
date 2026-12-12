# Delivery list field metadata parity — 2026-12-08

InboundDeliveryListController and OutboundDeliveryListController had Inquiry-template columns instead of their legacy table metadata. Both delivery ID columns also pointed to DocumentType.INQUIRY. The table metadata now follows admin/js/supplyChain/InboundDeliveryList.js and OutboundDeliveryList.js.

| Visible order | Inbound delivery | Outbound delivery |
|---|---|---|
| 1 | inboundDeliveryUIModel.id | outboundDeliveryUIModel.id |
| 2 | inboundDeliveryUIModel.statusValue | outboundDeliveryUIModel.statusValue |
| 3 | inboundDeliveryUIModel.refWarehouseId | outboundDeliveryUIModel.refWarehouseId |
| 4 | inboundDeliveryUIModel.refWarehouseName | outboundDeliveryUIModel.refWarehouseName |
| 5 | inboundDeliveryUIModel.prevProfDocTypeValue | outboundDeliveryUIModel.nextProfDocTypeValue |
| 6 | inboundDeliveryUIModel.prevProfDocId | outboundDeliveryUIModel.nextProfDocId |
| 7 | deliveryDoneBy.executionTime | — |

Each list retains its first UUID metadata entry as a hidden row identity sentinel. The legacy ID, warehouse ID, related document ID, and inbound execution-time widths become 180 numeric pixels; warehouse name becomes 150. The original label keys, field keys, status/document icons, and docPopConfig values are preserved. Missing English/Chinese table-label keys were added. The existing inbound search migration remains in place; outbound search parity was outside this table-field change.

The restored previous/next document ID columns use docTypeFieldName. AsyncEmbeddedListSection now resolves that type for each row and uses the referenced manager's loadDocument instead of the list controller's delivery loader. Static document types continue to work.

## Migration tool audit

PageModuleCopier already calls ListControllerMigrator.migrate after copying the page template. ListControllerMigrator already extracts and replaces the full legacy getDefaultPageMeta object, including its table fieldMetaList. It requires legacyUIProjectUrl and legacyRootNodeListControllerUrl; with neither supplied, it skips legacy migration. The earlier invocation that produced these controllers was not available, so the exact historical reason the template fields remained is unconfirmed.

Fixed gaps:

- Protect fieldMetaList arrays from section-level cleanup and button-label enrichment, preserving nested column properties.
- Ignore brackets/braces in strings and comments when extracting metadata.
- Inject a DocumentManagerFactory namespace import for legacy document icons/formats and convert RefControl.Ids to RefControlIds.
- Fail when an explicitly configured legacy file/page object is missing or the target page object cannot be patched, instead of silently retaining template fields.

The full tool replaces search metadata too; it was not rerun against these customized controllers. Only the table metadata was migrated into the existing controllers. MIGRATION_GUIDE.md documents the configuration and preservation contract.

## Verification and limits

21 tests passed across deliveryListFieldMeta, deliveryListPopover, inboundDeliverySearch, and i18nConfig. The metadata tests evaluate verbatim legacy array fixtures and compare every property after the numeric-width/hidden-UUID adaptations. The popover tests cover two different types in separate rows, manager binding, static types, and missing registration.

All migration-tool Java sources compile. ListControllerMigratorTest passes exact inbound/outbound metadata comparisons, target patch preservation, import idempotency, and nested column metadata preservation. It reads the actual legacy files and does not mutate the UI.

TypeScript reports 200 existing diagnostics compared with the previous 201-diagnostic baseline, with no added diagnostics after path/line normalization. The old dynamic docPopConfig union-access error is removed. Both repository whitespace checks pass. No live backend/browser test was run.

The legacy warehouse popup UUID path ('refWarehouseUUID' at the row root) is preserved exactly, although the current delivery DTOs expose that value under the delivery header. WarehouseManager is also still a declared stub in DocumentManagerFactory, so warehouse quick views remain placeholders. This change establishes table metadata parity; it does not repair those pre-existing warehouse quick-view issues.

Artifacts: ../outputs/2026-12-08_delivery-list-field-meta/validation.txt, manifest.json, typecheck.log, typecheck-comparison.json, and staged copies.

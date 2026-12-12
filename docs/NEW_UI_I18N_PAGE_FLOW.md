# How i18n works in the new UI: page flow and implementation findings

Originally researched: **2026-11-27**. Working label flow synchronized: **2026-12-01**. Project: `/Users/I043125/work2/IntelligentUI`.

This document describes the current React application, using Purchase Contract list, root editor, and item editor pages as the main trace. It covers shared controllers and components, other modules' locale files, and existing migration documents. The findings reflect the local working tree, including uncommitted changes. The label sections include the implemented shared resolver and the confirmed runtime fix. Earlier locale-audit figures remain dated research snapshots.

For the reported label regression in material/warehouse sub-selection controls, see [§14: special case — sub-selection i18n regression](#14-special-case--sub-selection-i18n-regression). That section records the resolved regression and the current shared field-label process.

## 1. Overall design

The new UI uses **i18next + react-i18next**. Translation JSON is imported into JavaScript modules. Business managers register their resources as a side effect of being imported. Controllers turn translation keys in page metadata into strings, then generic React components render those strings. Some components instead translate directly through `useTranslation()` or the shared `i18n.t()` instance.

There are three distinct sources of displayed text:

| Source | Examples | How text reaches the page |
|---|---|---|
| i18next JSON resources | Field labels, section titles, navigation, button text | Manager registration → key resolution → translated string |
| Backend responses | Status/priority option text, record display values, error messages | API → options/record/message → renderer |
| Help-document JSON in `public/` | Sidebar explanation paragraphs | Language-specific HTTP fetch → help-list builder → sidebar |

The normal React page flow does not wait for jQuery `.properties` loading. However, legacy jQuery i18n functions remain in some TypeScript utilities and exception paths; migration is incomplete there.

```mermaid
flowchart TD
    A[App and router imports] --> B[i18n/index.ts initializes i18next]
    B --> C[menu and dashboard resources]
    A --> D[Page or controller imports its manager]
    D --> E[Manager imports en and zh JSON]
    E --> F[addResourceBundle registers domain and foundation namespaces]
    F --> G[Controller builds raw page metadata]
    G --> H[Resolve namespace, prefix, aliases, and fallback]
    H --> I[Translate field labels and title maps]
    I --> J[AsyncPage and section components]
    J --> K[AsyncField, inputs, tables, and process buttons]
```

## 2. Initialization and resource registration

### App initialization

[src/i18n/index.ts](/Users/I043125/work2/IntelligentUI/src/i18n/index.ts:1) initializes the shared instance with:

```ts
{
  lng: 'zh',
  fallbackLng: 'en',
  ns: ['menu', 'dashboard'],
  defaultNS: 'commonElements',
  resources: { en: { menu, dashboard }, zh: { menu, dashboard } },
  interpolation: { escapeValue: false }
}
```

The initial language is always `zh`. There is no configured browser-language detector or language persistence. `escapeValue: false` relies on React escaping rendered text.

Only `menu` and `dashboard` resources are registered here. `defaultNS: 'commonElements'` selects a default namespace; it does **not** load its JSON. A module must register that resource before bare default-namespace lookups can work.

[src/main.tsx](/Users/I043125/work2/IntelligentUI/src/main.tsx:17) imports the initializer, and managers also import the same instance. The dependency graph is the relevant ordering mechanism: a manager depends on the i18n module, so initialization runs before that manager registers resources. The comment in `main.tsx` says i18n must precede App, but the textual App import is actually earlier.

### Manager registration

[PurchaseContractManager.ts](/Users/I043125/work2/IntelligentUI/src/services/logistics/PurchaseContractManager.ts:35) imports both languages and registers:

```ts
i18n.addResourceBundle('en', 'purchaseContract', enPurchaseContract, true, false);
i18n.addResourceBundle('zh', 'purchaseContract', zhPurchaseContract, true, false);
```

The manager also registers the foundation namespaces its pages need: `commonElements`, `docInvolveParty`, `docActionNode`, `docFlowNode`, and `docMatItem`. Other managers follow the same pattern with their own dependencies. `DocumentItemMultiSelect.tsx` independently registers `documentItemSelect`; `InboundDeliveryMultiSelect.ts` independently registers `inboundDelivery`.

The last two arguments mean deep merge and no overwrite of existing values. Repeated imports/registrations do not replace existing strings. This also means an edited translation can remain old during hot reload if registration attempts to merge over a previously registered value; a full reload recreates the store.

Both languages are loaded together. There is no configured i18next HTTP backend for ordinary labels. Resource registration happens at module evaluation, not through a page's translation-fetch callback.

[src/router/index.tsx](/Users/I043125/work2/IntelligentUI/src/router/index.tsx:1) statically imports the routed pages. Their manager dependencies therefore register during application startup in the current routing design. Per-manager ownership does not currently imply loading only when a route is visited.

### Resource layout

Resource inventories change as managers are migrated; the original audit counted 18 JSON files per language. A namespace is the registration name, not the directory or filename.

| JSON location below `src/i18n/locales/{en,zh}/` | Namespace |
|---|---|
| `menu.json`, `Dashboard.json` | `menu`, `dashboard` |
| `foundation/commonElements.json` | `commonElements` |
| `foundation/DocInvolveParty.json` | `docInvolveParty` |
| `foundation/DocActionNode.json` | `docActionNode` |
| `foundation/DocFlowNode.json` | `docFlowNode` |
| `foundation/DocMatItem.json` | `docMatItem` |
| `foundation/DocumentItemSelect.json` | `documentItemSelect` |
| `supplyChain/PurchaseContract.json` | `purchaseContract` |
| `supplyChain/PurchaseRequest.json`, `Inquiry.json`, `WarehouseStore.json` | `purchaseRequest`, `inquiry`, `warehouseStore` |
| `logistics/InboundDelivery.json`, `OutboundDelivery.json` | `inboundDelivery`, `outboundDelivery` |
| `logistics/PurchaseReturnOrder.json`, `QualityInspectOrder.json` | `purchaseReturnOrder`, `qualityInspectOrder` |
| `coreFunction/Material.json`, `StandardMaterialUnit.json` | `material`, `standardMaterialUnit` |
| `coreFunction/MaterialStockKeepUnit.json` | `materialStockKeepUnit`; its item object also registers `materialSKUUnit` |
| `coreFunction/Warehouse.json` | `warehouse`; its submodel objects also register `warehouseArea` and `warehouseStoreSetting` |

For example, Purchase Contract code is under `pages/logistics/` and `services/logistics/`, but its JSON is under `supplyChain/`. Namespace resolution does not depend on those directory names.

## 3. Translation keys and controller configuration

### Namespace versus JSON path

```text
purchaseContract:purchaseContract.name
└ namespace       └ nested JSON path
```

The English resource contains `purchaseContract.name = 'Contract Name'`; the Chinese resource contains `purchaseContract.name = '合同名称'`. The same file also contains `purchaseContractMaterialItem`, `messages`, `toolbar`, and other root objects.

[I18nConfig.ts](/Users/I043125/work2/IntelligentUI/src/types/platform/I18nConfig.ts:1) defines:

```ts
interface I18nConfig {
  primaryNs: string;
  keyPrefix: string;
  fallbackNs: string;
  subNsAliases?: Record<string, string>;
}
```

Purchase Contract manager configuration differs for root and item pages:

| Configuration | `primaryNs` | `keyPrefix` | `fallbackNs` |
|---|---|---|---|
| `getI18nRootConfig()` | `purchaseContract` | `purchaseContract` | `commonElements` |
| `getI18nItemConfig()` | `purchaseContract` | `purchaseContractMaterialItem` | `commonElements` |

These methods return lookup descriptors. **The top-level `addResourceBundle()` calls perform registration; calling a config method is not the loading step.**

The base controller obtains root configuration from `getServiceManager()?.getI18nRootConfig()`. [PurchaseContractMaterialItemController.tsx](/Users/I043125/work2/IntelligentUI/src/pages/logistics/purchaseContract/PurchaseContractMaterialItemController.tsx:45) overrides this to select the item configuration.

### Exact key-resolution rules

[ServiceUtilityHelper.resolveI18nKey()](/Users/I043125/work2/IntelligentUI/src/services/ServiceUtilityHelper.ts:35) returns a **key**, not translated text. Its caller normally passes the result to `i18n.t()`. The base controller retains a forwarding static method for compatibility; the implementation lives in the utility.

| Input | Rule | Result |
|---|---|---|
| `purchaseContract:purchaseContract.name` | Contains `:`: pass through | Same key |
| `docInvolveParty.purchaseToOrgPartyName` | First dot segment matches a configured alias | `docInvolveParty:purchaseToOrgPartyName` |
| `name` on a root page | Try primary namespace plus root prefix | `purchaseContract:purchaseContract.name` |
| `unit` on an item page | Try primary namespace plus item prefix | `purchaseContract:purchaseContractMaterialItem.unit` |
| `refWarehouseName` on a root page | Primary value missing/empty: use foundation fallback | `commonElements:refWarehouseName` |

For an unqualified key whose dot prefix is not an alias, the resolver prepends the configured prefix to the **entire** input. Writing `purchaseContract.name` with the root config therefore attempts `purchaseContract:purchaseContract.purchaseContract.name`. Use `name`, or the fully qualified key.

Two fallback mechanisms operate independently:

1. i18next's `fallbackLng: 'en'` searches English when the current language lacks a value.
2. The utility probes the primary key with `defaultValue: ''`; only if the result is falsy does it return the foundation key.

Consequently, a primary key missing in Chinese but present in English resolves to the **English domain label**, before the utility considers a Chinese foundation label. Explicitly qualified keys and alias keys bypass the utility's foundation fallback; i18next language fallback still applies.

If nothing resolves, callers without an explicit `defaultValue` display the remaining key path. In the runtime probe, an unknown `commonElements:__missing__` returned `__missing__`, and an unregistered `purchaseContract:purchaseContract.name` returned `purchaseContract.name`. The namespace prefix need not appear in the visible failure text.

## 4. Root and item editor page flow

The Purchase Contract root route follows:

```text
PurchaseContractEditPage
  → DocumentEditPage(usePurchaseContractEditController)
  → useDocumentEditController → useServiceEntityEditController
  → PurchaseContractEditController
  → buildAsyncPageMeta()
  → AsyncEditorPage → AsyncPage
  → AsyncSectionFactory → concrete section
  → AsyncEditUnion → AsyncField → InputFieldUnion → input renderer
```

The generic edit hook loads the record/new document and extra action configuration. [DocumentEditPage.tsx](/Users/I043125/work2/IntelligentUI/src/components/page/DocumentEditPage.tsx:146) builds translated metadata once loading permits rendering. Record loading is asynchronous; ordinary translation lookup uses the already registered resources.

### What `buildAsyncPageMeta()` changes

[ServiceEditController.ts](/Users/I043125/work2/IntelligentUI/src/controllers/ServiceEditController.ts:412) reads `getPageMeta()`, attaches the current record as `parentContent`, and adapts the layout to the generic renderer:

- It translates `tabTitle` and `sectionTitle` directly through `i18n.t()` and stores them in a page `labelObject`. These title properties should contain fully qualified keys when they need a domain namespace.
- For a separate section `titleLabelKey`, it applies controller configuration before translation. This supports bare keys used by category sections.
- It maps `tabTitle` to `titleLabelKey` and supplies section IDs/categories.
- It calls `ServiceUtilityHelper.resolveFieldMetaLabels(fields, { i18nConfig })` for each direct section field list. This fills `fieldLabel`, preserves explicit label text, and recursively resolves inline `postFieldMeta` lists. See §14.2 for the shared precedence rules.

Example:

```ts
// Controller metadata
{ fieldName: 'grossPriceDisplay', labelKey: 'grossPrice' }

// Adapter lookup
i18n.t('purchaseContract:purchaseContract.grossPrice')

// Renderer receives the original metadata plus translated fieldLabel
```

The distinction matters: `fieldName` selects record/form data; `labelKey` selects displayed text. Display fields such as `grossPriceDisplay` and `amountLabel` can use a different translation key.

### More Purchase Contract examples: which bundle does each label use?

Think of every qualified key as **`bundleName:keyInsideThatBundle`**. The prefix before `:` selects a registered bundle; the part after `:` selects a value inside its JSON. The page can use several bundles. These examples were checked against the current English and Chinese resource files on **2026-11-30**.

**Case 1 — a field belonging to the contract header:**

```ts
// Metadata in the root editor
{ fieldName: 'grossPriceDisplay', labelKey: 'grossPrice' }

// Root config selects bundle 'purchaseContract', JSON object 'purchaseContract'.
i18n.t('purchaseContract:purchaseContract.grossPrice')
// English: 'Total Contract Price'; Chinese: '总成交价格'
```

Read this as: open the `purchaseContract` bundle, open its `purchaseContract` object, and read `grossPrice`. The repeated name is intentional: the first name identifies the bundle; the second identifies an object inside that bundle.

**Case 2 — a field belonging to a contract item:**

```ts
// Metadata in the item editor
{ fieldName: 'refUnitName', labelKey: 'unit' }

// Item config selects the same bundle, but a different JSON object.
i18n.t('purchaseContract:purchaseContractMaterialItem.unit')
// English: 'Unit'; Chinese: '单位'
```

The bundle still starts with `purchaseContract`, but the key after `:` starts with `purchaseContractMaterialItem`. Root and item labels share a JSON file and occupy different objects inside it.

**Case 3 — a shared confirmation button:**

```ts
i18n.t('commonElements:confirm')
// English: 'Confirm'; Chinese: '确定'
```

This selects `confirm` directly from the `commonElements` bundle. There is no extra object prefix because `confirm` is a root JSON property. Purchase Contract uses this shared text in its confirmation dialogs.

**Case 4 — labels inside the material control:**

`MaterialRegisteredUnit` gets the root config from `MaterialStockKeepUnitManager` and uses the shared key resolver:

```ts
const config = MaterialStockKeepUnitManager.getI18nRootConfig();
i18n.t(ServiceUtilityHelper.resolveI18nKey('refMaterialSKUId', config));
// commonElements:refMaterialSKUId → '物料编号' in Chinese
i18n.t(ServiceUtilityHelper.resolveI18nKey('packageStandard', config));
// materialStockKeepUnit:materialStockKeepUnit.packageStandard → '规格'
```

The root model's specification wording takes precedence over a common fallback. These strings become field-meta `labelValue` and then `fieldLabel` through the shared list method. Direct `docMatItem:packageStandard` remains a valid foundation lookup with its own wording, `物料规格`.

**Case 5 — shared workflow and party labels:**

```ts
// Submit confirmation dialog
i18n.t('docActionNode:submitWarnTitle')
// English: 'Confirm Submit'; Chinese: '确定提交该凭证'

// Purchasing department label, using the configured party alias
i18n.t('docInvolveParty:purchaseToOrgPartyName')
// English: 'Purchasing Dept Name'; Chinese: '采购部门名称'
```

Here is the exact bundle/file/key relationship for those examples, plus two more contract fields. Paths are below `src/i18n/locales/{en,zh}/`:

| Bundle before `:` | JSON file | Key after `:` | Chinese value |
|---|---|---|---|
| `purchaseContract` | `supplyChain/PurchaseContract.json` | `purchaseContract.name` | 合同名称 |
| `purchaseContract` | `supplyChain/PurchaseContract.json` | `purchaseContract.grossPrice` | 总成交价格 |
| `purchaseContract` | `supplyChain/PurchaseContract.json` | `purchaseContractMaterialItem.unit` | 单位 |
| `purchaseContract` | `supplyChain/PurchaseContract.json` | `purchaseContractMaterialItem.quantity` | 数量 |
| `commonElements` | `foundation/commonElements.json` | `confirm` | 确定 |
| `commonElements` | `foundation/commonElements.json` | `refMaterialSKUId` | 物料编号 |
| `docMatItem` | `foundation/DocMatItem.json` | `packageStandard` | 物料规格 |
| `docActionNode` | `foundation/DocActionNode.json` | `submitWarnTitle` | 确定提交该凭证 |
| `docInvolveParty` | `foundation/DocInvolveParty.json` | `purchaseToOrgPartyName` | 采购部门名称 |

The bundle names are assigned by `addResourceBundle()` registration. Opening a Purchase Contract page does not automatically prepend `purchaseContract` to every translation. Each qualified call explicitly chooses where to find its text.

### What `labelObject` actually contains

For page titles, `labelObject` is a flat map keyed by the original string:

```ts
labelObject['purchaseContract:purchaseContract.purchaseContractSection']
```

The dots and colon are part of that property name. `AsyncPage` and section title renderers use direct `labelObject[key]` lookup. This map is **not automatically the entire domain resource bundle**, and it does not contain every field label. Fields normally receive text through their own `fieldLabel`.

Some component label maps are nested instead. `AsyncSectionFactory` can apply a section `labelPath` through `fetchObjValueByPath()`, while [AsyncField.tsx](/Users/I043125/work2/IntelligentUI/src/components/control/AsyncField.tsx:69) calls the shared list resolver, which supports exact flat keys, nested paths, and field-name/last-subpath lookup. These are separate contracts; do not assume every label map has the same shape.

`AsyncField` normalizes field lists before rendering. Literal `labelValue` takes precedence; an existing `fieldLabel` is otherwise retained. Intentional empty strings remain empty. `InputFieldUnion` forwards the resolved string into the concrete input; standard `InputField` renders it as the form label. Those components do not need the controller's namespace configuration.

Item editors reuse the same adaptation and input rendering with the item prefix. `DocItemEditController.buildAsyncPageMeta()` additionally supplies breadcrumb identifiers.

## 5. List page, search panel, and table flow

[PurchaseContractListPage.tsx](/Users/I043125/work2/IntelligentUI/src/pages/logistics/purchaseContract/PurchaseContractListPage.tsx:10) follows:

```text
usePurchaseContractListController
  → manager side-effect import registers resources
  → useDocumentListController creates PurchaseContractListController
  → buildAsyncListPageMeta()
  → AsyncListPage → AsyncPage → section factory
      ├ SEARCH → AsyncSearchSection → AsyncSearchUnion/AsyncEditUnion → AsyncField
      └ EMBEDLIST → AsyncEmbeddedListSection → controller.buildColumns() → ProTable
```

[ServiceListController.buildAsyncListPageMeta()](/Users/I043125/work2/IntelligentUI/src/controllers/ServiceListController.ts:423) translates direct section titles into `labelObject`, resolves dropdown button `labelPath`/`titlePath` keys into that map, and adds translated `fieldLabel` values to direct section fields. It exposes the controller as `parentController` and `listTable`.

Table headings are also built by `buildColumns()` through `i18n.t(this.resolveKey(...))`. [resolveFieldLabelKey()](/Users/I043125/work2/IntelligentUI/src/services/ServiceUtilityHelper.ts:812) chooses:

1. Explicit `labelKey`, if truthy.
2. `index` for the first column when its index is zero and no explicit key is set.
3. The last subpath of `fieldName`, or the field name itself.

For example, `purchaseContractUIModel.name` plus `labelKey: 'name'` resolves to the root Contract Name label. `fieldName` can contain a model prefix without that prefix becoming part of the label key.

Search tabs are generated through `extendDocSearchTabFieldMeta()`. `AsyncSearchSection` translates their headings with `commonElements` keys and renders Search/Reset text and confirmation copy through common keys. **The list metadata adapter only maps direct section fields; it does not recursively translate all fields in `embeddedTabMetaList`.** Nested search fields therefore rely on their supplied metadata/label maps and downstream field-label handling. This is a useful place to inspect when a search field has no label. The older `buildSearchFields()` helper has another convention, `commonElements:fields.<key>`; it should not be assumed to represent every field in the current Async search renderer.

In root-editor embedded item tables, headings prefer the adapter's `fieldLabel`, then `labelKey`, then `fieldName`. Toolbar labels for adding/exporting/uploading embedded items use direct lookups in the supplied label map and can fall back to the key itself.

## 6. Process buttons and workflow actions

The current Async renderer consumes `processButtonMeta` and `processButtonGroupArray`.

1. `AsyncPage.initProcessButtonFromPageMeta()` resolves callback names and processes button groups.
2. Dropdown entries use `labelPath` and `titlePath`. On the list page, the controller has already inserted module-resolved text under those exact keys in `labelObject`.
3. `resolveButtonElementLabel()` prefers existing text, then direct label-map lookup, then a `commonElements` lookup and direct-key fallback.
4. `ProcessButtonArray` converts ordinary buttons and expands document-action placeholders using action configuration.

[ProcessButtonArray.convertButtonMetaCore()](/Users/I043125/work2/IntelligentUI/src/components/control/ProcessButtonArray.tsx:91) chooses label text in this order: existing/custom text → `labelObject[targetId]` → `labelContent[targetId]` → `commonElements:<targetId>` → `docActionNode:<targetId>`/ID fallback. Tooltip titles use an existing title or the corresponding title key in label maps; this function does not apply the same final i18n fallback to titles.

For Purchase Contract's New dropdown, `newFromInquiry`, `newFromInquiryTitle`, `newFromRequest`, and `newFromRequestTitle` are domain keys under `purchaseContract`. The list adapter supplies those strings so the generic dropdown need not know the module prefix.

Workflow confirmation titles/messages are also translated in `ServiceEditController` using `docActionNode` with explicit defaults. `DocumentEditController.getActionNodeLabelObj()` resolves guidance notification text from `docActionNode`. Permission and allowed-action configuration come from backend/controller logic; translation determines the visible copy.

The descriptor-based `getProcessButtons()` helper uses `commonElements:actions.<key>`, whereas the Async conversion path uses flat common/action-node keys. These paths coexist and have different lookup conventions.

## 7. Shared controls, breadcrumbs, messages, and help

### Composite controls

`MaterialRegisteredUnitController` uses `MaterialStockKeepUnitManager.getI18nRootConfig()`; `WarehouseAndAreaUnionController` uses `WarehouseManager.getI18nRootConfig()`. Each manager registers resources on import. Each controller translates its label template using `ServiceUtilityHelper.resolveI18nKey`, then merges caller labels. The wrappers pass the effective label map and the hook's assembled metadata to `AsyncField`.

`useSubSelectUnion` assembles fields, wires selection, and merges `includedFieldMetaList`. Caption normalization happens afterward in `AsyncField` through `ServiceUtilityHelper.resolveFieldMetaLabels`, including inline unit fields. Callers supply captions or label-key mappings when a data field has no translation under its own name.

`RefControl` resolves string references such as `labelObject: 'label'` against parent context. `DocumentItemMultiSelect` and `SrcSelectInputUnion` still have their own constructor translation snapshots. See §14 for the working sub-selection process.

### Breadcrumbs and messages

[PageHeaderBreadcrumb.tsx](/Users/I043125/work2/IntelligentUI/src/components/page/PageHeaderBreadcrumb.tsx:102) translates qualified `pageTitlePath` keys directly; an unqualified path uses the supplied label object. It then combines the title prefix with the record/backend header value. Translation of the prefix does not translate a business record's name.

Success messages are translated at call time through `i18n.t()` in controllers. Backend error text can pass through as provided. The older `ServiceExceptionHelper` path still uses the legacy reflective utility; see the migration gaps below.

### Help paragraphs use HTTP loading

[HelpDocumentService.loadHelpDocument()](/Users/I043125/work2/IntelligentUI/src/services/HelpDocumentService.ts:29) chooses the explicit language argument or `i18n.language`, then fetches:

```text
/i18n/help/<module>/<name>_<language>.json
```

On a non-success response, it retries `<name>.json`. It does **not** implement i18next's language fallback chain or automatically retry `_en.json`. Help text is not an ordinary i18next namespace bundle.

`buildHelpList()` combines paragraph text from these files, translated field titles supplied by a label resolver, and backend status labels. The Purchase Contract help assets currently include unsuffixed, `_en`, and `_zh` variants under `public/i18n/help/supplyChain/`.

`useDocumentEditRightBar` starts help/sidebar initialization in an effect depending on `[uuid, enabled]`. Changing only the i18next language does not rerun this effect.

## 8. What happens when the user switches language

[LanguageSwitcher.tsx](/Users/I043125/work2/IntelligentUI/src/components/LanguageSwitcher.tsx:5) uses `useTranslation()` and calls `i18n.changeLanguage('en')` or `i18n.changeLanguage('zh')`. React-i18next hook consumers react to the language event. A plain `i18n.t()` call translates in the language current **when that call executes**; it does not itself subscribe a component or invalidate a memo.

| Area | Current switching behavior supported by the code |
|---|---|
| Navigation groups | `MainLayout` uses `useTranslation()` and rebuilds `getNavGroups()` with `[i18n.language]` |
| Components using `useTranslation()` | Hook-based translation consumers can rerender for the language event |
| List-page translated metadata | Purchase Contract page memoizes metadata with `[controller]`; the generic list controller memo depends on selection/data, not language |
| Edit-page metadata | Rebuilt when `DocumentEditPageBody` renders, but the body/core edit hook has no dedicated language subscription |
| Table/search memoized descriptors | Some memo dependency lists contain metadata/controller inputs but no language |
| Multi-select instance labels | Loaded in constructors; no explicit language-change reload |
| Sidebar help paragraphs | Initialization effect depends on UUID/enabled, not language |
| Ant Design built-in strings | App `ConfigProvider` always receives `enUS` |
| Backend language/session | Login sends fixed Chinese settings; switcher does not update them |

Therefore, switching can produce mixed-language UI. Some labels update immediately, some change after another state update or remount, and others remain as stored strings. A layout rerender alone does not guarantee every translated metadata object is recomputed.

[App.tsx](/Users/I043125/work2/IntelligentUI/src/App.tsx:38) hardcodes `locale={enUS}`. Date-picker, pagination, and other Ant Design defaults are separate from application JSON labels. [apiClient.ts](/Users/I043125/work2/IntelligentUI/src/api/apiClient.ts:63) sends `accept-language: 'zh-CN'` and body `languageCode: 'zh_CN'` during login. Backend metadata text can consequently remain Chinese after the UI switches to English.

Reloading the application initializes `lng: 'zh'` again. The switcher does not save the choice to local/session storage.

## 9. Other descriptor flow still present

`ServiceEditController.buildSections()` remains available:

```text
getDefaultPageMeta()
  → convertPageMetaToSectionsJson()
  → editDescriptorResolver.resolveSection()
  → resolved descriptors
```

[editDescriptorResolver.ts](/Users/I043125/work2/IntelligentUI/src/controllers/editDescriptorResolver.ts:55) translates field labels, rule `messageKey`s, section/tab titles, upload labels, static option keys, and item-table headings. Backend-driven select options use returned `id`/`text` or configured model fields; the resolver does not translate those returned strings through locale JSON.

This explains the older documents describing `EditPageShell` and JSON descriptor resolution. The current Purchase Contract routed pages mount the Async page components instead. In particular, do not assume the descriptor resolver's validation/option translation automatically runs for every Async field.

## 10. Confirmed gaps and practical implications

| Finding | Evidence | Practical implication |
|---|---|---|
| Cached labels are not consistently invalidated by language changes | List-page/controller memos, constructor label maps, sidebar effect | Complete live switching needs an explicit language dependency/subscription at the relevant owner, plus rebuilding/refetching stored text |
| UI-library locale stays English | `App.tsx` fixed `enUS` | Application labels and built-in component copy can disagree |
| Backend language stays Chinese at login | Fixed login header/body language values | Server-owned options/messages need a separate language/session contract |
| Legacy reflective pipeline remains | `ServiceUtilityHelper.ts` declares `$`, `jQuery`, and `getCommonI18n`; `setNodeI18nPropertiesByConfig()` calls `$.i18n.prop` | TypeScript declarations do not provide runtime globals; invoking these paths requires the old environment or a completed port |
| Exception path still invokes that pipeline | `ServiceExceptionHelper.setI18nProperties()` delegates to the utility | Migration discussion C16 is not proof that error translation was fully implemented |
| Legacy document i18n loader also remains | `DocumentManagerFactory.getDocumentI18nPromise()` calls `jQuery.i18n.properties` and `getLan()` | Generic document-flow/helper code should be traced before treating it as React-native |
| Caption and title maps have different roles | Direct and inline field captions share the field-list resolver; the page title map is partial | Supply composite-control label context explicitly; toolbar/title maps are separate from field captions |
| Locale file/import casing differs | Files are `menu.json` and `commonElements.json`; initializer/managers import `Menu.json` and `CommonElements.json` | Current macOS resolves these; a case-sensitive build environment may fail |
| English/Chinese keys differ in six bundles | Recursive JSON key comparison below | Missing Chinese keys can fall back to English; keys missing in both can display raw text |

The remaining `setI18nPropertiesAsync*` utilities concern backend service-document metadata and still include legacy Vue callback/property operations. Their names should not be interpreted as the ordinary label-loading mechanism for current pages. `DocFlowWidgetArray` explicitly comments that its old reflective loading step is skipped.

### Locale key comparison

In the original 2026-11-27 audit, all 18 matching English/Chinese JSON pairs parsed successfully. Twelve pairs had matching recursive leaf-key sets; six did not:

| JSON file | Keys only in English | Keys only in Chinese |
|---|---:|---:|
| `logistics/InboundDelivery.json` | 11 | 17 |
| `logistics/OutboundDelivery.json` | 11 | 17 |
| `logistics/PurchaseReturnOrder.json` | 11 | 17 |
| `logistics/QualityInspectOrder.json` | 11 | 17 |
| `supplyChain/Inquiry.json` | 11 | 17 |
| `supplyChain/WarehouseStore.json` | 11 | 17 |

Examples include English `inboundDelivery.planExecutionDate` and `inboundDelivery.refDocumentSection`, while Chinese includes `inboundDelivery.requireExecutionDate`, contract-related keys, and different attachment-section names. This suggests copied module templates have diverged. Key-set equality, including Purchase Contract's equality, does not establish translation quality or that all keys used by code exist.

## 11. Existing work-migration documents and how to use them

| Existing document | Useful content | Qualification against current code |
|---|---|---|
| [frontend/I18N_SYSTEM_ANALYSIS.md](../frontend/I18N_SYSTEM_ANALYSIS.md) | Detailed old Vue/jQuery reflective loading flow | Target portion describes `IntelligentServiceUI`, Vue 3, and vue-i18n; it is not the current React implementation |
| [docs/MIGRATION_CONVERSATIONS.md](MIGRATION_CONVERSATIONS.md) | C2 descriptor flow; C16 jQuery-to-i18next discussion; later label/toolbar/composite-control fixes | Historical decisions and proposed work must be checked against source; C16's proposed `systemResource` JSON is absent from the current locale tree |
| [docs/MIGRATION_GUIDE_STANDARD_DOCUMENT.md](MIGRATION_GUIDE_STANDARD_DOCUMENT.md) | JSON creation, manager registration, root/item config, sidebar help, menu integration | Good migration reference; some snippets and path casing need verification against current files |
| [docs/MIGRATION_PATTERN.md](MIGRATION_PATTERN.md) | Mapping legacy resources to new JSON, module ownership | Its statement that config methods register bundles is imprecise: registration occurs at module scope. Its enum-key checklist also differs from current guidance to keep backend-owned map text on the backend |
| [docs/ComparasionComponents/InputFields.md](ComparasionComponents/InputFields.md) | Pre-resolved label propagation into inputs | Useful for tracing the renderer's input contract |
| [docs/SubSelectUnion_MIGRATION_PLAN.md](SubSelectUnion_MIGRATION_PLAN.md) | Composite selector migration and legacy i18n hook | Current label-flow note points to the shared list resolver; the remaining plan preserves earlier migration history |
| [docs/plan-backend-error-handling-migration.md](plan-backend-error-handling-migration.md) | Backend error copy versus local fallback text | Describes migration choices; not evidence that the separate exception reflective pipeline is complete |

The new UI's own `CLAUDE.md` also contains an older four-namespace/POC description. The current initializer, manager registration calls, and routed pages provide the implementation evidence for this document.

## 12. How to trace or add labels for a new page

1. Identify the actual routed page and its controller/manager import chain. Check that the needed JSON bundles are registered before translation.
2. Choose the manager's root or item config to match the JSON object holding the field labels.
3. Add real translations to both language files. Use bare field keys with controller configuration, alias keys for shared submodels, or fully qualified keys for cross-object lookups.
4. Use explicit `labelKey` when the data/display property differs from the translation key. For tab/section title properties translated directly, use fully qualified keys.
5. Inspect the translated output from `buildAsyncPageMeta()` or `buildAsyncListPageMeta()`: direct `fieldLabel` values and title/button entries in `labelObject` should already be strings.
6. For field lists built outside the page controller, call `ServiceUtilityHelper.resolveFieldMetaLabels(fields, { i18nConfig, labelObject })` before rendering. `AsyncField` already does this for sub-selection controls, including inline fields. Supply consumer wording such as `amount` explicitly; toolbar/title maps have their own contract.
7. Keep backend-owned select/map text in the backend response contract. Adding a JSON field label does not translate the option values.
8. Verify live switching for the page's stored/memoized text separately from successful translation on first render.

A useful debugging sequence is:

```ts
// Run against the application's existing i18n instance.
i18n.language
i18n.hasResourceBundle('zh', 'purchaseContract')
i18n.t('purchaseContract:purchaseContract.name')

// Then inspect the controller's namespace config and rendered metadata.
controller.buildAsyncPageMeta()     // editor
controller.buildAsyncListPageMeta() // list
```

If direct `i18n.t()` returns the correct string but the page does not, inspect metadata propagation and memo/instance lifetime. If the direct lookup fails, inspect resource registration, namespace/prefix, JSON key, and current/fallback language.

## 13. Original research verification (2026-11-27)

This summary is based on source tracing of the initializer, router, manager registrations, root/item/list controllers, generic hooks, Async page/section/input components, process buttons, composite controls, breadcrumbs, help service, login client, and legacy utility/exception paths. Existing workspace migration documents were searched and compared with that source.

Read-only runtime probes used the installed i18next library and the actual `resolveI18nKey()` method extracted from its TypeScript source. They verified Chinese/English field lookup, alias routing, qualified-key passthrough, missing-key behavior, English fallback inside a primary namespace, extension of the namespace list by registration, and retention of old values with `overwrite: false`. Recursive JSON comparison verified the 18 locale pairs and mismatch counts above.

No full application build, browser language-switch test, or backend integration test was run for this documentation-only task. Live-switch limitations are supported by the source subscriptions and dependency lists; exact visible behavior on each page also depends on incidental rerenders and component lifetime.

## 14. Special case — sub-selection i18n regression

**Resolved and synchronized: 2026-12-01.** The user confirmed that material labels render correctly at runtime after the shared field-meta normalization fix. The actual source names are `MaterialRegisteredUnit.tsx`, `useSubSelectUnion.ts`, and `WarehouseAndAreaUnion.tsx`.

### 14.1 Current working process

Normal pages and composite controls use the same caption-normalization method:

```mermaid
flowchart TD
    M[Manager registers JSON and returns I18nConfig] --> P[ServiceEditController builds page fields]
    M --> C[Material or warehouse controller translates label template]
    O[Caller labels and overrides] --> C
    C --> H[useSubSelectUnion assembles fields and merges overrides]
    H --> A[AsyncField receives metadata and effective labelObject]
    P --> U[ServiceUtilityHelper.resolveFieldMetaLabels]
    U --> A
    A --> U2[Same utility preserves resolved labels and processes inline fields]
    U2 --> I[InputFieldUnion receives fieldLabel and resolvedLabel]
    I --> F[InputField or SelectField supplies the form label]
```

`ServiceEditController.buildAsyncPageMeta()` calls the utility with its root/item `i18nConfig`. `AsyncField` calls it with the effective `labelObject`, covering fields created later inside composite controls. Previously resolved labels are retained, so the second pass does not translate literal captions again.

The method prepares metadata; input components render the returned text. Correct constructor text alone is insufficient: `labelValue` must reach the renderer as `fieldLabel`.

### 14.2 Reusable method and label precedence

The implementation is [ServiceUtilityHelper.resolveFieldMetaLabels()](/Users/I043125/work2/IntelligentUI/src/services/ServiceUtilityHelper.ts:920):

```ts
const fieldsWithLabels = ServiceUtilityHelper.resolveFieldMetaLabels(fieldMetaList, {
  i18nConfig,  // optional manager root/item descriptor
  labelObject, // optional caller/component label map
});
```

It returns copies of the supplied fields and recursively processes `postFieldMeta` without mutating caller metadata. Individual fields delegate to `getDefLabelFieldMeta`:

| Order | Source | Handling |
|---|---|---|
| 1 | String `labelValue` | Literal text, including an intentional empty string |
| 2 | Existing string `fieldLabel` | Preserve the resolved caption, including empty text |
| 3 | `labelObject` | Use `labelKey ?? fieldName ?? fieldKey`; exact flat key first, then nested path |
| 4 | Last field-name subpath | Without an explicit `labelKey`, try the final segment in the label map |
| 5 | Manager `i18nConfig` | Translate the effective key with `i18n.t(resolveI18nKey(key, config))` |
| 6 | Effective key | Retain it when neither a caption nor configuration resolves it |

`resolveI18nKey` remains the single namespace/prefix/alias/foundation-fallback implementation. `resolveFieldMetaLabels` adds list traversal and the caption handoff. The redundant `buildI18nLabelObject` helper and hardcoded default-namespace tables were removed.

### 14.3 Normal page controllers and shared rendering

[ServiceEditController.buildAsyncPageMeta()](/Users/I043125/work2/IntelligentUI/src/controllers/ServiceEditController.ts:467) delegates its section fields:

```ts
fieldMetaList: ServiceUtilityHelper.resolveFieldMetaLabels(
  (section.fieldMetaList ?? []).filter(field => field.fieldName),
  { i18nConfig },
),
```

[AsyncField.tsx](/Users/I043125/work2/IntelligentUI/src/components/control/AsyncField.tsx:69) calls:

```ts
ServiceUtilityHelper.resolveFieldMetaLabels(fieldMetaList, { labelObject });
```

Its memo depends on the field list and label map. Top-level and inline `postFieldMeta` inputs use the resulting `fieldLabel`. `InputFieldUnion` forwards `resolvedLabel ?? fieldMeta.fieldLabel` as the input's ProForm `label`.

The regression previously displayed raw names despite correct `labelValue`:

| Metadata | Before normalization | Working caption |
|---|---|---|
| `refMaterialSKUUUID`, `labelValue: '物料编号'` | `refMaterialSKUUUID` | 物料编号 |
| `packageStandard`, `labelValue: '规格'` | `packageStandard` | 规格 |
| `amount`, `labelValue: '采购数量'` | `amount` | 采购数量 |
| `refWarehouseUUID`, `labelValue: '来源仓库'` | `refWarehouseUUID` | 来源仓库 |
| Inline `refUnitUUID`, map containing `refUnitUUID: '计量单位'` | `refUnitUUID` | 计量单位 |

### 14.4 MaterialRegisteredUnit and manager resources

The controller's `getI18nConfig()` returns `MaterialStockKeepUnitManager.getI18nRootConfig()`. That manager now registers common/foundation resources, `materialStockKeepUnit`, `materialSKUUnit`, and referenced material resources on import. The main/item bundle is `coreFunction/MaterialStockKeepUnit.json` in both languages, converted from legacy property files with their original wording.

The constructor translates its existing label template through the shared key resolver and applies `Object.assign(this.label, props.labelObject)`. Caller captions, custom keys, and deliberate empty strings take precedence. The wrapper passes `controller.labelObject` and the hook's final field list to `AsyncField`.

Field-meta methods supply translated `labelValue`. The hook merges `includedFieldMetaList` before `AsyncField` normalizes labels. Quantity visibility remains opt-in through supplied `amount`/`amount2`/other amount labels; the Purchase Contract item descriptor supplies its own quantity wording.

The final runtime caption fix changed `AsyncField` and the utility. It did not require another label-processing change in `MaterialRegisteredUnit` or `useSubSelectUnion`. A missing entry in the label template does not create a translation; supply a caption or supported key for additional domain wording.

### 14.5 WarehouseAndAreaUnion and custom fields

The controller's `getI18nConfig()` now returns `WarehouseManager.getI18nRootConfig()`. That manager registers `commonElements`, `warehouse`, `warehouseArea`, and `warehouseStoreSetting`. Root and submodel resources come from `coreFunction/Warehouse.json` in both languages.

Its constructor follows the same template translation and caller merge. Computed getters read the effective map. Explicit `labelWarehouse*` props take precedence, and `labelWarehouse*Key` props keep captions independent of renamed data fields. The warehouse-ID metadata now uses `comLabelWarehouseId`, so its explicit caption/key overrides reach the renderer too.

For custom/waste warehouse fields, supply the explicit label prop, the matching custom map entry, or a `labelWarehouse*Key` pointing to supported wording. Renaming a data/UUID field alone does not define a translation. Partial caller maps preserve remaining default captions.

### 14.6 Option text and remaining scope

Form captions use `fieldLabel`; selected SKU/unit/area text comes from backend options. The caption fix leaves that selection data path in the hook and input component.

| Selection | Stored key | Option text source |
|---|---|---|
| Material/SKU base | `refMaterialSKUUUID` or registered-product alternate key | Backend model name/current ID-name option |
| Material unit levels 1–4 | `refUnitUUID`, `refUnitUUID2`, etc. | Simple backend `id`/`text` list |
| Warehouse base | Configured warehouse UUID field | Backend `name` |
| Warehouse area | Configured area UUID field | Backend `id` |

The hook assembles fields, forwards current `initValue`, wires base-model loading, refreshes dependent selects, and merges field overrides. It has no translation lifecycle and does not call the controller's `getI18nConfig()`. Material units omit sub-level `idField`/`textField` for simple-list mapping; warehouse areas configure `uuid`/`id`.

Remaining considerations are separate from the resolved caption handoff:

- Constructor labels and module-level modal headings are translation snapshots. The shared resolver uses the language current when called; it does not subscribe controls to language changes.
- Inline unit UUID fields need supplied captions/keys where their data names have no translation. Empty captions remain empty. Blanket quantity defaults would also alter amount visibility.
- The earlier selection probe found that warehouse-area sub-update settings omit configured field-copy lists and sub-model callbacks. Those data lifecycle paths were not changed or validated by this caption fix.
- Legacy reflective jQuery helpers remain for other code paths. These page/sub-selection captions use the i18next/shared field-list process.

### 14.7 Verification

Six rendered tests first reproduced the missing-caption handoff. After the fix and shared-method extraction, **23 focused tests passed**:

```sh
./node_modules/.bin/vitest run test/components/asyncFieldLabels.test.tsx test/services/i18nConfig.test.ts test/controllers/convertLegacyField.test.ts
```

Coverage includes literal captions, flat/nested keys, last-subpath lookup, existing page labels, empty strings, inline fields, caller metadata immutability, label-map changes on rerender, manager resources, material field overrides, warehouse overrides, nested aliases, and normal page-controller delegation.

TypeScript comparison found **no new diagnostics**; existing project errors remain. The user confirmed the material labels worked in the running UI. This verifies caption propagation, rather than all selection/data lifecycle or live language-switch behavior.

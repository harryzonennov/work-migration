import java.nio.file.*;
import java.util.*;

/** Read-only regression checks against actual legacy delivery controllers. */
public class ListControllerMigratorTest {
    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    static String tableFields(String pageMeta) {
        int section = pageMeta.lastIndexOf("sectionCategory:");
        int start = pageMeta.indexOf('[', pageMeta.indexOf("fieldMetaList:", section));
        return ListControllerMigrator.extractBalancedBlock(pageMeta, start, '[', ']');
    }
    static String compact(String text) {
        StringBuilder result = new StringBuilder();
        text.chars().filter(c -> !Character.isWhitespace(c)).forEach(c -> result.append((char)c));
        return result.toString();
    }
    public static void main(String[] args) throws Exception {
        String nl = String.valueOf((char)10);
        Path legacyRoot = Paths.get(args[0]);
        for (String name : List.of("InboundDelivery", "OutboundDelivery")) {
            String legacy = Files.readString(legacyRoot.resolve("js/supplyChain/" + name + "List.js"));
            String pageMeta = ListControllerMigrator.extractGetDefaultPageMetaBlock(legacy);
            check(pageMeta != null, name + " page metadata missing");
            String converted = ListControllerMigrator.convertPageMetaToTypeScript(pageMeta, name);
            String expected = compact(tableFields(pageMeta)).replaceAll("minWidth:'([0-9]+)px'", "width:$1");
            String actual = compact(tableFields(converted)).replace("labelKey:'id',hidden:trueasconst,", "");
            check(actual.equals(expected), name + " legacy field metadata changed");
            check(tableFields(converted).contains("hidden: true as const"), "UUID sentinel must be hidden");
            String target = "import type { ListColumnJson } from '@/controllers/ListPageTypes';" + nl
                    + "class Test { protected getDefaultPageMeta() { return { fieldMetaList: [] }; }" + nl
                    + "customMethod() { return 'preserved'; } }";
            String patched = ListControllerMigrator.patchGetDefaultPageMeta(target, converted);
            check(patched.contains("customMethod() { return 'preserved'; }"), "Patch damaged following method");
            check(patched.contains(tableFields(converted)), "Patch left template fields in place");
            patched = ImportRegistry.injectAll(patched);
            check(patched.contains("import * as DocumentManagerFactory from"), "Document icon import missing");
            check(patched.contains("import { RefControlIds }"), "Search reference import missing");
            check(ImportRegistry.injectAll(patched).equals(patched), "Imports must be idempotent");
            System.out.println(name + ": exact field metadata parity and patch/import checks passed");
        }
        String sample = String.join(nl, "{", " sectionMetaList: [{",
            " sectionCategory: AsyncSection.sectionCategory.EMBEDLIST,",
            " titleIcon: 'remove-section-icon',", " fieldMetaList: [{", " fieldName: 'doc.id',",
            " label: 'keep-column-label',", " titleIcon: 'keep-column-icon',",
            " url: 'keep-column-url',", " note: '} ]', // } ]",
            " settings: { choices: ['first', 'second'] }", " }]", " }]", "}");
        String converted = ListControllerMigrator.convertPageMetaToTypeScript(sample, "doc");
        check(converted.contains("keep-column-label"), "Column label deleted by section cleanup");
        check(converted.contains("keep-column-icon"), "Column icon deleted by section cleanup");
        check(converted.contains("keep-column-url"), "Column URL deleted by section cleanup");
        check(!converted.contains("remove-section-icon"), "Section cleanup did not run");
        check(tableFields(converted).contains("'second'"), "Nested metadata/string/comment truncated");
        System.out.println("Nested metadata preservation checks passed");
    }
}

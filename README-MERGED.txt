JsEngine 1.2.0 - merged CustomMMOItemsStats module

WHAT CHANGED
- CustomMMOItemsStats is now an internal JsEngine module.
- There is only one plugin entry point: me.cas.jsengine.JsEngine.
- Custom stats are loaded from plugins/JsEngine/custom-stats.yml and registered during JsEngine.onLoad().
- Supported stat types: DOUBLE, STRING, BOOLEAN, STRING_LIST.
- Existing stat GUI metadata is preserved: displayed-material, displayed-name,
  displayed-lore, and disallowed-types.
- JS_PASSIVE remains a STRING_LIST MMOItems stat and can store multiple script names.
- bStats is retained and follows options.bstats (true = enabled, false = disabled).
- No CustomMMOItemsStats.jar or CustomMMOItemsStats Maven dependency is used.

BUILD
1. Use Java 21 and Maven.
2. Put these existing server dependency JARs into this project's libs/ folder:
   - MMOItems-6.10.1-SNAPSHOT.jar
   - MythicLib-dist-1.7.1-SNAPSHOT.jar
3. Run: mvn clean package
4. Output: target/JsEngine-1.2.0.jar

INSTALL
- Install JsEngine-1.2.0.jar, MMOItems, and MythicLib on the server.
- Do NOT install CustomMMOItemsStats.jar.
- First startup creates plugins/JsEngine/custom-stats.yml from the bundled defaults.
- Edit custom-stats.yml to add/change stat definitions. Restart the server after
  changing stat definitions because MMOItems stat registration occurs during onLoad.
- /jsreload reloads JS scripts; it does not re-register MMOItems stats.

NOTE
The source archive supplied for this handoff does not contain the two local JARs,
so this package is a source project and has not been compiled in this environment.

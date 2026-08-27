# Building PoorEChest into a .jar

You need **JDK 25** — Minecraft 26.1 and newer require it, so the plugin is
compiled against it too. `java -version` should say 25. You also need an
internet connection the first time, so the build tool can download `paper-api`.

If you use Gradle, it must be **Gradle 9.1.0 or newer** — that is the first
release able to run on JDK 25.

PoorEChest bundles no libraries, so there is no shading step — the plain jar
task produces the finished plugin.

---

## Option 0 — Let GitHub build it (no local setup at all)

`.github/workflows/build.yml` is included. Push this folder to a GitHub repo
and GitHub compiles the jar for you on every push — you need nothing installed
locally.

```bash
git init
git add .
git commit -m "PoorEChest"
git branch -M main
git remote add origin https://github.com/<you>/PoorEChest.git
git push -u origin main
```

Then on GitHub: **Actions** tab → click the newest run → wait for the green
tick → scroll to **Artifacts** → download **PoorEChest-jar**. Unzip it and the
plugin jar is inside.

You can also trigger a build by hand from the Actions tab (**Build** →
**Run workflow**), no push needed.

**Tagged releases:** push a tag starting with `v` and the workflow also creates
a GitHub Release with the jar attached, ready to link to people:

```bash
git tag v1.0.0
git push origin v1.0.0
```

---

## Option 1 — Gradle (recommended)

Gradle handles Paper's new `26.1.2.build.+` version format natively, so you
don't have to look up a build number.

```bash
cd PoorEChest
gradle build          # or ./gradlew build if you generate a wrapper first
```

Result: **`build/libs/PoorEChest-1.0.0.jar`**

No Gradle installed? Either grab it from https://gradle.org/install/, or open
the `PoorEChest` folder in IntelliJ IDEA — it detects `build.gradle.kts`,
downloads everything itself, and you run the **build** task from the Gradle
panel on the right.

---

## Option 2 — Maven

Maven has no version wildcard, so `pom.xml` pins an exact Paper build. Before
building, open this page and check that the version in `<paper.version>` still
exists:

https://repo.papermc.io/repository/maven-public/io/papermc/paper/paper-api/

Update the property if it doesn't, then:

```bash
cd PoorEChest
mvn clean package
```

Result: **`target/PoorEChest-1.0.0.jar`**

---

## Option 3 — No build tool at all

Download `paper-api-<version>.jar` from the repo link above into the project
folder, then:

```bash
cd PoorEChest
mkdir -p out
javac -release 25 -cp paper-api-*.jar -d out $(find src/main/java -name '*.java')
cp -r src/main/resources/. out/
jar cf PoorEChest.jar -C out .
```

Result: **`PoorEChest.jar`**

---

## Installing

1. Drop the jar into your server's `plugins/` folder.
2. Restart the server (don't use `/reload` on Folia).
3. `config.yml` and `data/` are generated under `plugins/PoorEChest/`.
4. Grant the tiers, e.g. with LuckPerms:

```
/lp group vip permission set poorechest.rows.4 true
/lp group mvp permission set poorechest.rows.6 true
```

## If compilation fails

The likely cause is an API signature that moved between Paper releases — I
wrote these sources against the documented 26.1 API but could not compile them
against the real jar (no access to `repo.papermc.io` from where they were
written). Send me the `javac` error output and I'll patch it.

import sbt.internal.io.Source
import play.sbt.PlayImport.PlayKeys.playRunHooks
import com.typesafe.sbt.web.SbtWeb
import com.typesafe.sbt.web.Import.pipelineStages
import com.typesafe.sbt.web.Import._
import com.typesafe.sbt.gzip.Import.gzip
import com.typesafe.sbt.digest.Import.digest
import com.github.sbt.jacoco.JacocoPlugin.autoImport._

// .jvmopts holds the heap settings for development and CI. SBT reads it
// automatically for the build JVM and we read it here for forked JVMs.
val heapOpts = IO
  .readLines(file(".jvmopts"))
  .filter(l => l.startsWith("-Xmx") || l.startsWith("-Xms"))

// Heap settings baked into the production start script by sbt dist. Kept apart
// from .jvmopts so development can start small without changing production.
val prodHeapOpts = Seq("-Xmx3g", "-Xms3g")

// Reads a boolean from a system property, falling back to an environment
// variable. The property wins so a flag can be passed as `sbt -Dname=true`
// through wrappers that don't forward the environment, such as docker exec.
def buildFlag(
  property: String,
  env: String,
  default: Boolean = false
): Boolean =
  sys.props
    .get(property)
    .orElse(sys.env.get(env))
    .map(v => v == "true" || v == "1")
    .getOrElse(default)

// Fast mode is what bin/sbt-native and bin/test-fast turn on. It trades the
// CI defaults for a quick edit-compile-test loop on a developer machine: a
// small forked test JVM, terse test output, and a hosts file that points the
// docker service names at local containers. It never applies in the docker
// images or in CI, which don't set the flag.
val fastMode = buildFlag("civiform.fast", "CIVIFORM_FAST")

// Coverage is off in fast mode because sbt-jacoco instruments every class each
// time the test classpath is built, whether or not a report is wanted. It
// stays on everywhere else, so bin/run-test-ci and bin/run-test-coverage get
// their jacoco task. -Dciviform.coverage=true turns it on in fast mode too.
val coverageEnabled =
  buildFlag("civiform.coverage", "CIVIFORM_COVERAGE", default = !fastMode)

// JVM flags for the forked test JVM in fast mode. They keep its footprint
// small and its output quiet. CIVIFORM_TEST_HEAP overrides the heap cap.
val fastTestJvmOpts = Seq(
  "-Xmx" + sys.env.getOrElse("CIVIFORM_TEST_HEAP", "1g"),
  "-Xss1m",
  "-XX:+UseSerialGC",
  "-XX:-UsePerfData",
  // Mockito attaches an agent at runtime and Guice uses sun.misc.Unsafe. The
  // JVM warns about both on every run.
  "-XX:+EnableDynamicAgentLoading",
  "-XX:-PrintWarnings",
  // The docker images run in UTC. Match them whatever the host is set to.
  "-Duser.timezone=UTC"
) ++ (if (sys.props("java.specification.version").toInt >= 23)
        Seq("--sun-misc-unsafe-memory-access=allow")
      else Seq.empty)

// Written by bin/test-fast. Maps db, dev-oidc and mock-web-services to
// 127.0.0.1 so tests resolve the same names they do in docker.
val fastTestHostsFile =
  settingKey[File]("Hosts file for the forked test JVM in fast mode")

// Written by bin/test-fast before each run. Holds key=value settings for
// parallel test forks and shared-Postgres database names so bin/test-fast can
// change fork count without restarting the sbt server.
val fastTestConfigFile =
  settingKey[File]("Runtime test fork/DB config file for fast mode")

def readFastTestConfig(file: File): Map[String, String] =
  if (!file.exists) Map.empty
  else
    IO.readLines(file)
      .map(_.trim)
      .filter(l => l.nonEmpty && !l.startsWith("#") && l.contains("="))
      .map { line =>
        val Array(k, v) = line.split("=", 2)
        k.trim -> v.trim
      }
      .toMap

def resolveRemoteCacheDir(baseDir: File): File =
  sys.env
    .get("CIVIFORM_COMPILE_CACHE")
    .filter(_.nonEmpty)
    .map(file)
    .getOrElse {
      if (fastMode) {
        val xdg = sys.env
          .get("XDG_CACHE_HOME")
          .filter(_.nonEmpty)
          .getOrElse(sys.props("user.home") + "/.cache")
        file(xdg) / "civiform-sbt-cache"
      } else {
        baseDir / ".." / "build-cache"
      }
    }

val errorProneVersion = "2.53.0"

// Flags errorprone needs on Java 16+ to reach javac internals. Keep in sync
// with .sbtopts.
val errorProneJvmFlags = Seq(
  "--add-exports=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED",
  "--add-exports=jdk.compiler/com.sun.tools.javac.file=ALL-UNNAMED",
  "--add-exports=jdk.compiler/com.sun.tools.javac.main=ALL-UNNAMED",
  "--add-exports=jdk.compiler/com.sun.tools.javac.model=ALL-UNNAMED",
  "--add-exports=jdk.compiler/com.sun.tools.javac.parser=ALL-UNNAMED",
  "--add-exports=jdk.compiler/com.sun.tools.javac.processing=ALL-UNNAMED",
  "--add-exports=jdk.compiler/com.sun.tools.javac.tree=ALL-UNNAMED",
  "--add-exports=jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED",
  "--add-opens=jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED",
  "--add-opens=jdk.compiler/com.sun.tools.javac.comp=ALL-UNNAMED"
)

// Custom errorprone checks for the server. Each check is a BugChecker listed
// in META-INF/services. See errorprone-checks/README.md.
lazy val errorproneChecks = (project in file("errorprone-checks"))
  .configure(p => if (coverageEnabled) p else p.disablePlugins(JacocoPlugin))
  .settings(
    name := "civiform-errorprone-checks",
    // Build into the root project's target directory. The docker images keep
    // server/target in a volume, so this stops a container from writing
    // root-owned class files into the checkout, where they would also clash
    // with an sbt running on the host.
    target := (LocalRootProject / baseDirectory).value / "target" / "errorprone-checks",
    autoScalaLibrary := false,
    crossPaths := false,
    libraryDependencies ++= Seq(
      "com.google.errorprone" % "error_prone_check_api" % errorProneVersion % "provided",
      "com.google.errorprone" % "error_prone_test_helpers" % errorProneVersion % Test,
      "junit" % "junit" % "4.13.2" % Test,
      "com.github.sbt" % "junit-interface" % "0.13.3" % Test
    ),
    // javac has no --add-opens, so the checks compile with every package in
    // errorProneJvmFlags passed as --add-exports.
    javacOptions ++= Seq("-encoding", "UTF-8", "-Xlint:unchecked", "-Werror") ++
      errorProneJvmFlags.map(_.replace("--add-opens=", "--add-exports=")),
    Test / fork := true,
    Test / javaOptions ++= errorProneJvmFlags,
    Test / testOptions := Seq(
      Tests.Argument(TestFrameworks.JUnit, "-a", "-v", "-q")
    ),
    publish / skip := true,
    // sbt dist packages this project's jars. Skip javadoc, as root does,
    // because javadoc rejects the javac-only flags above.
    Compile / packageDoc / publishArtifact := false,
    Compile / doc / sources := Seq.empty
  )

lazy val root = (project in file("."))
  .enablePlugins(PlayJava, PlayEbean, SbtWeb)
  .configure(p => if (coverageEnabled) p else p.disablePlugins(JacocoPlugin))
  // Builds the custom checks first and puts them on the compile classpath,
  // which errorProneCompilerOptions passes as the annotation processor path.
  // "provided" keeps them out of the runtime classpath and out of sbt dist.
  .dependsOn(errorproneChecks % "provided")
  .aggregate(errorproneChecks)
  .settings(
    name := """civiform-server""",
    version := "0.0.1",
    crossScalaVersions := Seq("2.13.18", "3.3.3"),
    scalaVersion := crossScalaVersions.value.head,
    maintainer := "uat-public-contact@google.com",
    libraryDependencies ++= Seq(
      // Provides in-memory caching via the Play cache interface.
      // More info: https://www.playframework.com/documentation/2.8.x/JavaCache
      caffeine,
      guice,
      javaJdbc,
      javaWs,
      // Collections
      "com.google.guava" % "guava" % "33.8.0-jre",
      "com.google.auto" % "auto-common" % "1.2.2",

      // JSON libraries
      "com.jayway.jsonpath" % "json-path" % "3.0.0",
      "com.fasterxml.jackson.datatype" % "jackson-datatype-guava" % "2.23.0",
      "com.fasterxml.jackson.datatype" % "jackson-datatype-jdk8" % "2.23.0",
      "com.fasterxml.jackson.module" %% "jackson-module-scala" % "2.23.0",
      "com.fasterxml.jackson.dataformat" % "jackson-dataformat-yaml" % "2.23.0",
      "com.google.inject.extensions" % "guice-assistedinject" % "6.0.0",

      // Templating
      "com.j2html" % "j2html" % "1.6.0",
      "org.thymeleaf" % "thymeleaf" % "3.1.7.RELEASE",
      "org.commonmark" % "commonmark" % "0.33.0",
      "org.commonmark" % "commonmark-ext-autolink" % "0.33.0",
      "com.googlecode.owasp-java-html-sanitizer" % "owasp-java-html-sanitizer" % "20261110.1",

      // Amazon AWS SDK
      "software.amazon.awssdk" % "s3" % "2.60.0",
      "software.amazon.awssdk" % "ses" % "2.60.0",

      // Microsoft Azure SDK
      "com.azure" % "azure-identity" % "1.19.0",
      "com.azure" % "azure-storage-blob" % "12.37.2",

      // Graph API
      "com.microsoft.graph" % "microsoft-graph" % "6.75.0",

      // Database and database testing libraries
      "org.postgresql" % "postgresql" % "42.7.15",
      "com.google.cloud.sql" % "postgres-socket-factory" % "1.31.2",
      "com.h2database" % "h2" % "2.5.252" % Test,

      // Metrics collection and export for Prometheus. See filters.PrometheusRequestMetricsFilter
      // and modules.PrometheusModule.
      "io.prometheus" % "simpleclient" % "0.16.0",
      "io.prometheus" % "simpleclient_common" % "0.16.0",
      "io.prometheus" % "simpleclient_hotspot" % "0.16.0",

      // Parameterized testing
      "pl.pragmatists" % "JUnitParams" % "1.1.1" % Test,

      // Testing libraries
      "org.assertj" % "assertj-core" % "3.27.7" % Test,
      // Excludes mockito-core so its newer transitive version doesn't override
      // the mockito-inline version pinned below.
      ("org.thymeleaf.testing" % "thymeleaf-testing" % "3.1.7.RELEASE" % Test)
        .exclude("org.mockito", "mockito-core"),
      "org.mockito" % "mockito-inline" % "5.2.0",

      // EqualsTester
      // https://javadoc.io/doc/com.google.guava/guava-testlib/latest/index.html
      "com.google.guava" % "guava-testlib" % "33.8.0-jre" % Test,

      // To provide an implementation of JAXB-API, which is required by Ebean.
      "jakarta.xml.bind" % "jakarta.xml.bind-api" % "4.0.5",
      "jakarta.activation" % "jakarta.activation-api" % "2.1.4",
      "org.glassfish.jaxb" % "jaxb-runtime" % "4.0.9",

      // Code autogeneration
      "org.projectlombok" % "lombok" % "1.18.48" % "provided",

      // Security libraries
      // pac4j core (https://github.com/pac4j/play-pac4j)
      "org.pac4j" %% "play-pac4j" % "13.0.3-PLAY3.0",
      "org.pac4j" % "pac4j-core" % "6.7.0",
      // basic http authentication (for the anonymous client)
      "org.pac4j" % "pac4j-http" % "6.7.0",
      // OIDC authentication
      "org.pac4j" % "pac4j-oidc" % "6.7.0",
      // SAML authentication
      "org.pac4j" % "pac4j-saml" % "6.7.0",

      // Autovalue
      "com.google.auto.value" % "auto-value-annotations" % "1.11.1",

      // Add AutoValue as a compile-only dependency, but strip out its shaded variant to avoid classpath conflicts
      "com.google.auto.value" % "auto-value" % "1.11.1" % "provided" exclude (
        "com.google.auto.value",
        "auto-value-shaded"
      ),
      // Errorprone
      "com.google.errorprone" % "error_prone_core" % errorProneVersion,
      "org.checkerframework" % "dataflow-errorprone" % "4.5.0",

      // Apache libraries for export
      "org.apache.commons" % "commons-csv" % "1.14.1",
      "commons-validator" % "commons-validator" % "1.11.0",

      // pdf library for export
      "com.itextpdf" % "itextpdf" % "5.5.13.7",
      // Phone number formatting and validation dependency
      "com.googlecode.libphonenumber" % "libphonenumber" % "9.0.45",

      // Slugs for deeplinking.
      "com.github.slugify" % "slugify" % "4.0.1",

      // Apache libraries for testing subnets
      "commons-net" % "commons-net" % "3.13.0",

      // Apache libraries for external Pekko connectors
      "org.apache.pekko" %% "pekko-connectors-s3" % "1.3.0",
      "org.apache.pekko" %% "pekko-connectors-google-cloud-storage" % "1.3.0",

      // Explicitly include Pekko libraries that otherwise would be
      // incompatible due to version mismatches with the default versions.
      "org.apache.pekko" %% "pekko-actor-typed" % "1.7.1",
      "org.apache.pekko" %% "pekko-serialization-jackson" % "1.7.1",
      "org.apache.pekko" %% "pekko-slf4j" % "1.7.1",
      "org.apache.pekko" %% "pekko-stream-testkit" % "1.7.1",

      // Apache library for byte detection
      "org.apache.tika" % "tika-core" % "4.2.0",

      // Url detector for program descriptions.
      "com.linkedin.urls" % "url-detector" % "0.1.17",

      // Override default Play logback version. We need to use logback
      // compatible with sl4j 2.0 because the latter pulled in by pac4j.
      "ch.qos.logback" % "logback-classic" % "1.6.8",

      // Swagger 2.0 Dependencies
      "io.swagger" % "swagger-core" % "1.6.17" exclude (
        "javax.validation",
        "validation-api"
      ),
      "io.swagger" % "swagger-parser" % "1.0.77",

      // OpenAPI 3.x Dependencies
      "io.swagger.core.v3" % "swagger-core" % "2.2.56",
      "io.swagger.parser.v3" % "swagger-parser" % "2.1.49",

      // JSON Schema validation
      "com.networknt" % "json-schema-validator" % "2.0.8",

      // Logstash to write JSON formatted log lines with logback
      "net.logstash.logback" % "logstash-logback-encoder" % "8.1"
    ),
    javacOptions ++= {
      val defaultCompilerOptions = Seq(
        "-encoding",
        "UTF-8",
        "-parameters",
        "-Xlint:unchecked",
        "-Xlint:deprecation",
        "-XDcompilePolicy=simple",
        "-implicit:class",
        // As of Java 21+ auto-discovery of annotation processors is more strict so they need to be explicitly declared now
        "-processor",
        "com.google.auto.value.processor.AutoValueProcessor,com.google.auto.value.processor.AutoOneOfProcessor,lombok.launch.AnnotationProcessorHider$AnnotationProcessor",
        // The compile option below is a hack that preserves generated files. Normally,
        // AutoValue generates .java files, compiles them into .class files, and then deletes
        // the .java files. This option keeps the .java files in the specified directory,
        // which allows an IDE to recognize the symbols.
        "-s",
        generateSourcePath(scalaVersion = scalaVersion.value)
      )
      defaultCompilerOptions
    },
    // Each configuration gets its own errorprone options so it can use its own
    // classpath as the processor path. Scoping them to the compile task keeps
    // Test from inheriting Compile's options.
    Compile / compile / javacOptions ++= errorProneCompilerOptions(
      customCheckOptions = customCheckOptions(),
      processorPath = (Compile / dependencyClasspath).value.files,
      baseDirectory = baseDirectory.value
    ),
    Test / compile / javacOptions := (Test / javacOptions).value ++ errorProneCompilerOptions(
      customCheckOptions = customCheckOptions(),
      // sbt-jacoco adds its agent to this classpath when coverage is on.
      // Leave it out so that turning coverage on doesn't change the compiler
      // options, which would recompile every test.
      processorPath = (Test / dependencyClasspath).value.files
        .filterNot(_.getName.startsWith("org.jacoco")),
      baseDirectory = baseDirectory.value
    ),

    // Keeps every second compile from recompiling everything, see
    // restampProducts.
    Compile / manipulateBytecode := restampProducts(
      (Compile / manipulateBytecode).value,
      fileConverter.value
    ),
    Test / manipulateBytecode := restampProducts(
      (Test / manipulateBytecode).value,
      fileConverter.value
    ),

    // Documented at https://github.com/sbt/zinc/blob/c18637c1b30f8ab7d1f702bb98301689ec75854b/internal/compiler-interface/src/main/contraband/incremental.contra
    // Recompile everything if >30% files have changed, to help avoid infinite
    // incremental compilation.
    // (but still allow some incremental building for speed.)
    incOptions := incOptions.value.withRecompileAllFraction(.3),
    // After 2 transitive steps, do more aggressive invalidation
    // https://github.com/sbt/zinc/issues/911
    incOptions := incOptions.value.withTransitiveStep(2),
    pipelineStages := Seq(digest, gzip), // plugins to use for assets
    // Enable digest for local dev so that files can be served cached improving
    // page speed and also browser tests speed.
    Assets / pipelineStages := Seq(digest, gzip),

    // Allow tests to print to stdout when running in forking mode (default)
    Test / outputStrategy := Some(StdoutOutput),
    // Use test config for tests
    Test / javaOptions += "-Dconfig.file=conf/application.test.conf",
    // Play 2.9 started using a dynamically assigned port number. Setting it in the
    // application.test.conf file didn't have any effect so we set it here.
    Test / javaOptions += "-Dtestserver.port=9000",
    // Uncomment the following line to disable JVM forking, which allows attaching a remote
    // debugger (https://stackoverflow.com/a/57396198). This isn't disabled unilaterally
    // since running in non-forked mode means we have to pass in javaOptions a bit awkwardly,
    // can only pass in system properties (which is all we're doing right now), and we haven't
    // extensively tested that tests run the same way that they do in forked mode.
    // Test / fork := false,

    Test / testOptions := Seq(
      Tests.Argument(TestFrameworks.JUnit, junitArguments: _*)
    ),

    javaOptions ++= heapOpts,
    // testOnly on the root project would also report "No tests to run" for
    // errorproneChecks. Fast mode names the classes to run, so skip that.
    testOnly / aggregate := !fastMode,
    // Fast mode replaces the heap settings above for the forked test JVM.
    Test / javaOptions := {
      val options = (Test / javaOptions).value

      if (fastMode)
        options.filterNot(o =>
          o.startsWith("-Xmx") || o.startsWith("-Xms")
        ) ++ fastTestJvmOpts
      else options
    },
    // Under project/target, where sbt clean leaves it alone.
    fastTestHostsFile := baseDirectory.value / "project" / "target" / "fast" / "hosts",
    fastTestConfigFile := baseDirectory.value / "project" / "target" / "fast" / "test-config",
    Test / javaOptions ++= {
      val hosts = fastTestHostsFile.value

      if (fastMode && hosts.exists)
        Seq(s"-Djdk.net.hosts.file=${hosts.getAbsolutePath}")
      else Seq.empty
    },
    // In fast mode, support running N forked test JVMs in parallel, each
    // targeting its own database in the shared Postgres instance.
    Test / parallelExecution := fastMode,
    Global / concurrentRestrictions := {
      if (fastMode) {
        val maxForks = sys.env
          .get("CIVIFORM_MAX_TEST_FORKS")
          .flatMap(v => scala.util.Try(v.toInt).toOption)
          .getOrElse(8)
        val procs =
          math.max(java.lang.Runtime.getRuntime.availableProcessors, maxForks)
        Seq(Tags.limit(Tags.Test, maxForks), Tags.limitAll(procs))
      } else {
        (Global / concurrentRestrictions).value
      }
    },
    Test / testGrouping := {
      val existing = (Test / testGrouping).value
      val baseJavaOptsAll = (Test / javaOptions).value
      val baseForkOpts = (Test / forkOptions).value
      val allTests = (Test / definedTests).value.sortBy(_.name)
      val hosts = fastTestHostsFile.value
      val cfgFile = fastTestConfigFile.value
      if (!fastMode) {
        existing
      } else {
        val cfg = readFastTestConfig(cfgFile)
        val requestedForks = cfg
          .get("forks")
          .flatMap(v => scala.util.Try(v.toInt).toOption)
          .getOrElse(1)
          .max(1)
        val pgHost = cfg.getOrElse("pg_host", "db")
        val pgPort = cfg.getOrElse("pg_port", "5432")
        val dbPrefix = cfg.getOrElse("db_prefix", "unittests")
        val testHeap = cfg.get("test_heap").filter(_.nonEmpty).getOrElse {
          sys.env.getOrElse(
            "CIVIFORM_TEST_HEAP",
            if (requestedForks > 1) "768m" else "1g"
          )
        }
        val baseJavaOpts = baseJavaOptsAll
          .filterNot(o =>
            o.startsWith("-Xmx") || o.startsWith("-Xms") ||
              o.startsWith("-Ddb.default.url=") || o
                .startsWith("-Djdk.net.hosts.file=")
          ) ++ Seq(s"-Xmx$testHeap") ++
          (if (hosts.exists)
             Seq(s"-Djdk.net.hosts.file=${hosts.getAbsolutePath}")
           else Seq.empty)

        val numGroups = math.min(requestedForks, math.max(1, allTests.size))
        val buckets = Array.fill(numGroups)(
          scala.collection.mutable.ArrayBuffer.empty[TestDefinition]
        )
        allTests.zipWithIndex.foreach { case (t, idx) =>
          buckets(idx % numGroups) += t
        }

        buckets.zipWithIndex.collect {
          case (tests, idx) if tests.nonEmpty =>
            val dbName =
              if (dbPrefix == "unittests" && numGroups == 1) "unittests"
              else s"${dbPrefix}_$idx"
            val jdbcUrl = s"jdbc:postgresql://$pgHost:$pgPort/$dbName"
            val opts = baseForkOpts
              .withRunJVMOptions(
                baseJavaOpts.toVector :+ s"-Ddb.default.url=$jdbcUrl"
              )
              .withEnvVars(
                baseForkOpts.envVars + ("TEST_DB_JDBC_STRING" -> jdbcUrl)
              )
            Tests.Group(s"fork-$idx", tests.toSeq, Tests.SubProcess(opts))
        }.toSeq
      }
    },
    Universal / javaOptions ++= prodHeapOpts.map("-J" + _),

    // Enable Java Assertions in Unit Tests
    Test / javaOptions += "-enableassertions",

    // When forking is disabled, we need to pass system properties to the running JVM.
    // We can only pass system properties (-D), not ones like -Xmx.
    Test / testOptions ++= Def.task {
      if (!(Test / fork).value) {
        Seq(Tests.Setup { _ =>
          (Test / javaOptions).value
            .collect { case opt if opt.startsWith("-D") => opt.substring(2) }
            .foreach { prop =>
              val Array(key, value @ _*) = prop.split("=", 2)
              System.setProperty(key, value.headOption.getOrElse(""))
            }
        })
      } else {
        Seq.empty
      }
    }.value,

    // Add the code-coverage folder to the list of things that will be cleaned when running `sbt clean`
    cleanFiles += baseDirectory.value / "code-coverage",

    // Turn off scaladoc link warnings
    Compile / doc / scalacOptions += "-no-link-warnings",
    // Turn off scaladoc
    Compile / packageDoc / publishArtifact := false,
    Compile / doc / sources := Seq.empty,

    // Save build artifacts to a cache that isn't shadowed by docker.
    // https://www.scala-sbt.org/1.x/docs/Remote-Caching.html
    // During the build step, we push build artifacts to the "build-cache" dir,
    // which is saved in the image file by the deploy process.
    // On later loads, we pull assets from that cache and incrementally compile,
    // any changes, plus the dynamically generated code (autovalue and routes).
    publish / skip := true,
    Global / pushRemoteCacheTo := Some(
      MavenCache("local-cache", resolveRemoteCacheDir(baseDirectory.value))
    ),
    Compile / remoteCacheId := {
      val baseId = (Compile / remoteCacheId).value
      val ep =
        if (sys.env.getOrElse("DISABLE_ERRORPRONE", "false") == "true") "noep"
        else "ep"
      s"$baseId-$ep"
    },
    Test / remoteCacheId := {
      val baseId = (Test / remoteCacheId).value
      val ep =
        if (sys.env.getOrElse("DISABLE_ERRORPRONE", "false") == "true") "noep"
        else "ep"
      s"$baseId-$ep"
    },
    Compile / pushRemoteCacheConfiguration := (Compile / pushRemoteCacheConfiguration).value
      .withOverwrite(true),
    Test / pushRemoteCacheConfiguration := (Test / pushRemoteCacheConfiguration).value
      .withOverwrite(true),

    // Load the "remote" cache on startup, but only into an empty target
    // directory. In Docker this hydrates from ../build-cache; on the host in
    // fast mode it hydrates from the shared worktree compile cache
    // (~/.cache/civiform-sbt-cache) so fresh worktrees skip cold compilation.
    Global / onLoad := {
      val previous = (Global / onLoad).value
      val cacheDir = resolveRemoteCacheDir(baseDirectory.value)
      val hasBuildCache =
        cacheDir.exists && Option(cacheDir.list).exists(_.nonEmpty)
      val hasCompiled =
        Option((crossTarget.value / "zinc").list).exists(_.nonEmpty)

      // compose the new transition on top of the existing one
      // in case your plugins are using this hook.
      if (hasBuildCache && !hasCompiled) startupTransition compose previous
      else previous
    },

    // Without coverage the jacoco task doesn't exist. Say how to get it
    // rather than failing with "Not a valid command".
    commands ++= {
      if (coverageEnabled) {
        Seq.empty
      } else {
        Seq(Command.command("jacoco") { state =>
          state.log.error("Coverage is off. Run sbt -Dciviform.coverage=true jacoco, or bin/run-test-coverage.")
          state.fail
        })
      }
    }
  )
// jacoco report settings. Only set when the plugin is enabled, otherwise sbt
// warns about unused keys on every load.
if (coverageEnabled) {
  Seq(
    jacocoReportSettings := JacocoReportSettings()
      .withFormats(JacocoReportFormats.HTML, JacocoReportFormats.XML),
    jacocoExcludes := Seq(
      "views*",
      "*Routes*",
      "services/settings/SettingsManifest"
    ),
    jacocoDirectory := baseDirectory.value / "code-coverage"
  )
} else {
  Seq.empty
}

// Include Thymeleaf HTML files when running 'sbt dist' when building the prod image.
// We need these in order for Thymeleaf to be able to use them for templating.
Universal / mappings ++= {
  val viewsDir = baseDirectory.value / "app" / "views"
  (viewsDir ** "*.html").get.map { file =>
    file -> s"app/views/${file.relativeTo(viewsDir).get.getPath}"
  }
}

// Define a transition to pull the "remote" (really local filesystem) cache on startup.
lazy val startupTransition: State => State = { s: State =>
  "pullRemoteCache" :: s
}

JsEngineKeys.engineType := JsEngineKeys.EngineType.Node

resolvers += "Shibboleth" at "https://build.shibboleth.net/nexus/content/groups/public"
dependencyOverrides ++= Seq(
  "com.fasterxml.jackson.core" % "jackson-databind" % "2.23.0",
  "com.fasterxml.jackson.core" % "jackson-core" % "2.23.0",
  "com.fasterxml.jackson.core" % "jackson-annotations" % "2.23"
)

// True when the bundler dev server serves js/css. False when Play serves the
// pre-built bundles in app/assets/dist.
lazy val useBundlerDevServer =
  sys.env.getOrElse("USE_BUNDLER_DEV_SERVER", "true").toBoolean

// Play run hooks only run when the app starts with sbt run (dev/test). They
// are not called when the app is precompiled with sbt dist (prod).
playRunHooks ++= {
  if (useBundlerDevServer) {
    Seq(BundlerDevServer(baseDirectory.value))
  } else {
    Seq(BundledAssetBuilder(baseDirectory.value))
  }
}

// Play's dev reloader watches all of app/ by default, so a ts/scss edit makes
// the next request run compile and the digest/gzip pipeline. The bundler dev
// server serves those files, so stop watching them. Play still serves the rest
// of app/assets and keeps watching it.
//
// Play reads this list once when `run` starts. Restart after adding a new
// top-level directory such as app/foo/ or app/assets/foo/. Play picks up new
// directories deeper than that without a restart.
PlayKeys.playMonitoredFiles := {
  val monitored = PlayKeys.playMonitoredFiles.value
  val appDir = (Compile / sourceDirectory).value.getCanonicalFile
  val assetsDir = (Assets / sourceDirectory).value.getCanonicalFile
  val bundlerOwnedDirs = Set("javascripts", "stylesheets")

  def subdirectories(dir: File): Seq[File] =
    IO.listFiles(dir).toSeq.filter(_.isDirectory).map(_.getCanonicalFile)

  if (useBundlerDevServer) {
    monitored.flatMap { dir =>
      if (dir.getCanonicalFile == appDir) {
        subdirectories(appDir).flatMap { subdir =>
          if (subdir == assetsDir) {
            subdirectories(assetsDir)
              .filterNot(d => bundlerOwnedDirs.contains(d.getName))
          } else {
            Seq(subdir)
          }
        }
      } else {
        Seq(dir)
      }
    }.distinct
  } else {
    monitored
  }
}

// Reload when the build.sbt file changes.
Global / onChangedBuildSource := ReloadOnSourceChanges

// bin/sbt-native leaves an sbt server running between commands. Stop it once
// it has been idle for a while so it doesn't hold memory nobody is using.
Global / serverIdleTimeout := {
  if (fastMode) {
    val minutes = sys.env.getOrElse("CIVIFORM_SBT_IDLE_MINUTES", "30").toLong
    Some(scala.concurrent.duration.FiniteDuration(minutes, "minutes"))
  } else {
    (Global / serverIdleTimeout).value
  }
}
// uncomment to show debug logging.
//logLevel := Level.Debug
//Compile / compile / logLevel := Level.Debug

// Register commands that run server in different modes from sbt shell.
addCommandAlias(
  "runDevServer",
  ";eval System.setProperty(\"config.file\", \"conf/application.dev.conf\");run"
)
addCommandAlias(
  "runBrowserTestsServer",
  ";eval System.setProperty(\"config.file\", \"conf/application.dev-browser-tests.conf\");run"
)

// Arguments for junit-interface. -a shows stack traces for assertion failures
// and -q hides the output of passing tests. CI and docker add -v to log every
// test as it starts and finishes. Fast mode drops that and the color codes so
// the output is a list of failures followed by a one line summary.
def junitArguments: Seq[String] =
  if (fastMode) Seq("-a", "-q", "-n", "--summary=2")
  else Seq("-a", "-v", "-q")

// Restores the class file stamps that go missing from the compile analysis.
//
// zinc stamps each class file with a hash and recompiles the sources of any
// class whose stamp no longer matches. After an incremental compile in an sbt
// that loaded the analysis from disk, only the classes that were just compiled
// still have a stamp. The rest are recorded as absent, which is what
// sbt-play-ebean's restamping produces when it can't resolve a path. The next
// compile then finds that nearly every class file "changed" and recompiles the
// whole project. With one sbt per command that is every second compile.
//
// Class files that already have a different kind of stamp are left alone.
def restampProducts(
  result: xsbti.compile.CompileResult,
  converter: xsbti.FileConverter
): xsbti.compile.CompileResult = {
  import sbt.internal.inc.{Analysis, Stamper}

  val analysis = result.analysis.asInstanceOf[Analysis]

  val stamps = analysis.relations.allProducts.foldLeft(analysis.stamps) {
    (stamps, product) =>
      val path = converter.toPath(product)

      val isAbsent = stamps.product(product).writeStamp == "absent"

      if (isAbsent && java.nio.file.Files.exists(path)) {
        stamps.markProduct(product, Stamper.forFarmHashP(path))
      } else {
        stamps
      }
  }

  result.withAnalysis(analysis.copy(stamps = stamps))
}

// scalaVersion is formatted as x.y.z, but we only want x.y in our path. This function
// removes the .z component and returns the path to the generated source file directory.
def generateSourcePath(scalaVersion: String): String = {
  val version = scalaVersion.split("\\.").take(2).mkString(".")
  s"target/scala-$version/src_managed/main"
}

// Flags for the custom checks in errorproneChecks. The checks run at their
// @BugPattern severity, so they aren't listed here. Passing a relative
// GeneratedSourceRoot ("target") keeps javacOptions identical across git
// worktrees so zinc's compile cache can be shared without invalidation.
def customCheckOptions(): String =
  "-XepOpt:CiviForm:GeneratedSourceRoot=target"

// javac options that run errorprone. Errorprone loads plugin checks such as
// errorproneChecks only from the annotation processor path. Setting
// -processorpath stops javac from looking for processors on the classpath, so
// pass the classpath here to keep AutoValue and Lombok working.
//
// Relativize entries inside baseDirectory so javacOptions contains no
// worktree-specific absolute paths (allowing shared compile cache hits across
// worktrees).
//
// Disable errorprone checking if the DISABLE_ERRORPRONE environment variable
// is set to true.
def errorProneCompilerOptions(
  customCheckOptions: String,
  processorPath: Seq[File],
  baseDirectory: File
): Seq[String] = {
  if (sys.env.getOrElse("DISABLE_ERRORPRONE", "false") == "true") {
    Seq.empty
  } else {
    val portableProcessorPath = processorPath
      .map(f =>
        f.relativeTo(baseDirectory)
          .map(_.getPath)
          .getOrElse(f.getAbsolutePath)
      )
      .mkString(java.io.File.pathSeparator)
    Seq(
      // Turn off the AutoValueSubclassLeaked error since the generated
      // code contains it - we can't control that.
      s"-Xplugin:ErrorProne -Xep:AutoValueSubclassLeaked:OFF -Xep:CanIgnoreReturnValueSuggester:OFF -XepDisableWarningsInGeneratedCode -Xep:WildcardImport:ERROR -Xep:CatchingUnchecked:ERROR -Xep:ThrowsUncheckedException:ERROR $customCheckOptions",
      "--should-stop=ifError=FLOW",
      "-Werror",
      "-processorpath",
      portableProcessorPath
    )
  }
}

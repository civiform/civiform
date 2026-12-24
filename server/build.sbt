import sbt.internal.io.Source
import play.sbt.PlayImport.PlayKeys.playRunHooks
import com.typesafe.sbt.web.SbtWeb
import com.typesafe.sbt.web.Import.pipelineStages
import com.typesafe.sbt.web.Import._
import com.typesafe.sbt.gzip.Import.gzip
import com.typesafe.sbt.digest.Import.digest
import com.github.sbt.jacoco.JacocoPlugin.autoImport._

// .jvmopts is the single source of truth for heap settings.
// SBT reads it automatically for the build JVM and we read it here for forked and production JVMs.
val heapOpts = IO
  .readLines(file(".jvmopts"))
  .filter(l => l.startsWith("-Xmx") || l.startsWith("-Xms"))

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
  .settings(
    name := "civiform-errorprone-checks",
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
      "com.fasterxml.jackson.datatype" % "jackson-datatype-guava" % "2.23.1",
      "com.fasterxml.jackson.datatype" % "jackson-datatype-jdk8" % "2.23.1",
      "com.fasterxml.jackson.module" %% "jackson-module-scala" % "2.23.1",
      "com.fasterxml.jackson.dataformat" % "jackson-dataformat-yaml" % "2.23.1",
      "com.google.inject.extensions" % "guice-assistedinject" % "6.0.0",

      // Templating
      "com.j2html" % "j2html" % "1.6.0",
      "org.thymeleaf" % "thymeleaf" % "3.1.7.RELEASE",
      "org.commonmark" % "commonmark" % "0.33.0",
      "org.commonmark" % "commonmark-ext-autolink" % "0.33.0",
      "com.googlecode.owasp-java-html-sanitizer" % "owasp-java-html-sanitizer" % "20261110.1",

      // Amazon AWS SDK
      "software.amazon.awssdk" % "s3" % "2.61.4",
      "software.amazon.awssdk" % "ses" % "2.61.4",

      // Microsoft Azure SDK
      "com.azure" % "azure-identity" % "1.19.1",
      "com.azure" % "azure-storage-blob" % "12.37.3",

      // Graph API
      "com.microsoft.graph" % "microsoft-graph" % "6.75.0",

      // Database and database testing libraries
      "org.postgresql" % "postgresql" % "42.7.15",
      "com.google.cloud.sql" % "postgres-socket-factory" % "1.31.3",
      "com.h2database" % "h2" % "2.6.260" % Test,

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

      // Architecture testing with ArchUnit
      "com.tngtech.archunit" % "archunit-junit4" % "1.4.2" % Test,

      // To provide an implementation of JAXB-API, which is required by Ebean.
      "jakarta.xml.bind" % "jakarta.xml.bind-api" % "4.0.6",
      "jakarta.activation" % "jakarta.activation-api" % "2.1.4",
      "org.glassfish.jaxb" % "jaxb-runtime" % "4.0.10",

      // Code autogeneration
      "org.projectlombok" % "lombok" % "1.18.48" % "provided",

      // Security libraries
      // pac4j core (https://github.com/pac4j/play-pac4j)
      "org.pac4j" %% "play-pac4j" % "13.0.3-PLAY3.0",
      "org.pac4j" % "pac4j-core" % "6.7.1",
      // basic http authentication (for the anonymous client)
      "org.pac4j" % "pac4j-http" % "6.7.1",
      // OIDC authentication
      "org.pac4j" % "pac4j-oidc" % "6.7.1",
      // SAML authentication
      "org.pac4j" % "pac4j-saml" % "6.7.1",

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
      "com.googlecode.libphonenumber" % "libphonenumber" % "9.0.46",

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
      "org.apache.tika" % "tika-core" % "4.3.0",

      // Url detector for program descriptions.
      "com.linkedin.urls" % "url-detector" % "0.1.17",

      // Override default Play logback version. We need to use logback
      // compatible with sl4j 2.0 because the latter pulled in by pac4j.
      "ch.qos.logback" % "logback-classic" % "1.6.10",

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
      customCheckOptions = customCheckOptions(target.value, baseDirectory.value),
      processorPath = (Compile / dependencyClasspath).value.files
    ),
    Test / compile / javacOptions := (Test / javacOptions).value ++ errorProneCompilerOptions(
      customCheckOptions = customCheckOptions(target.value, baseDirectory.value),
      processorPath = (Test / dependencyClasspath).value.files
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
      Tests.Argument(TestFrameworks.JUnit, "-a", "-v", "-q")
    ),

    javaOptions ++= heapOpts,
    Universal / javaOptions ++= heapOpts.map("-J" + _),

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
      MavenCache("local-cache", file(baseDirectory.value + "/../build-cache"))
    ),
    Compile / pushRemoteCacheConfiguration := (Compile / pushRemoteCacheConfiguration).value
      .withOverwrite(true),
    Test / pushRemoteCacheConfiguration := (Test / pushRemoteCacheConfiguration).value
      .withOverwrite(true),

    // Load the "remote" cache on startup.
    Global / onLoad := {
      val previous = (Global / onLoad).value
      // compose the new transition on top of the existing one
      // in case your plugins are using this hook.
      startupTransition compose previous
    }
  )
//jacoco report setting
jacocoReportSettings := JacocoReportSettings()
  .withFormats(JacocoReportFormats.HTML, JacocoReportFormats.XML)

jacocoExcludes := Seq("views*", "*Routes*", "services/settings/SettingsManifest")
jacocoDirectory := baseDirectory.value / "code-coverage"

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
  "com.fasterxml.jackson.core" % "jackson-databind" % "2.23.1",
  "com.fasterxml.jackson.core" % "jackson-core" % "2.23.1",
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

// scalaVersion is formatted as x.y.z, but we only want x.y in our path. This function
// removes the .z component and returns the path to the generated source file directory.
def generateSourcePath(scalaVersion: String): String = {
  val version = scalaVersion.split("\\.").take(2).mkString(".")
  s"target/scala-$version/src_managed/main"
}

// Flags for the custom checks in errorproneChecks. The checks run at their
// @BugPattern severity, so they aren't listed here. GeneratedSourceRoot makes
// the checks skip sources sbt generates under target/, such as Play routes.
// ProjectBase resolves the ${BASE} placeholder in the virtual file URIs zinc
// passes to javac. Both are URIs, so a path with spaces can't split the
// -Xplugin argument.
def customCheckOptions(target: File, baseDirectory: File): String =
  Seq(
    s"-XepOpt:CiviForm:GeneratedSourceRoot=${target.toURI}",
    s"-XepOpt:CiviForm:ProjectBase=${baseDirectory.toURI}"
  ).mkString(" ")

// javac options that run errorprone. Errorprone loads plugin checks such as
// errorproneChecks only from the annotation processor path. Setting
// -processorpath stops javac from looking for processors on the classpath, so
// pass the classpath here to keep AutoValue and Lombok working.
//
// Disable errorprone checking if the DISABLE_ERRORPRONE environment variable
// is set to true.
def errorProneCompilerOptions(
  customCheckOptions: String,
  processorPath: Seq[File]
): Seq[String] = {
  if (sys.env.getOrElse("DISABLE_ERRORPRONE", "false") == "true") {
    Seq.empty
  } else {
    Seq(
      // Turn off the AutoValueSubclassLeaked error since the generated
      // code contains it - we can't control that.
      s"-Xplugin:ErrorProne -Xep:AutoValueSubclassLeaked:OFF -Xep:CanIgnoreReturnValueSuggester:OFF -XepDisableWarningsInGeneratedCode -Xep:WildcardImport:ERROR -Xep:CatchingUnchecked:ERROR -Xep:ThrowsUncheckedException:ERROR $customCheckOptions",
      "--should-stop=ifError=FLOW",
      "-Werror",
      "-processorpath",
      processorPath.mkString(java.io.File.pathSeparator)
    )
  }
}

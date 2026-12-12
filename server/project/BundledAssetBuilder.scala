import play.sbt.PlayRunHook
import sbt.File

import scala.sys.process.Process

/** Bundles js/css assets (not used in prod builds). When running locally in dev
  * mode will watch for file changes and automatically rebuild. When running in
  * CI will only run and build once. Set SKIP_ASSET_WATCH=true to skip the
  * watcher in dev mode.
  */
object BundledAssetBuilder {
  def apply(base: File): PlayRunHook = {
    object BundledAssetBuilderHook extends PlayRunHook {
      var watchProcess: Option[Process] = None

      override def beforeStarted(): Unit = {
        println("Running BundledAssetBuilder build...")

        val ci = sys.env.get("CI").map(_.toLowerCase)
        val isWatch = ci match {
          case Some("false") => true
          case _             => false
        }

        // The watcher is a node process that stays resident for the whole
        // run. SKIP_ASSET_WATCH=true drops it for work that doesn't touch
        // ts/scss: the bundles are built once if they're missing and
        // otherwise left as they are.
        val skipWatch =
          sys.env.get("SKIP_ASSET_WATCH").exists(_.toLowerCase == "true")
        val hasBundles =
          Option(new File(base, "app/assets/dist").list()).exists(_.nonEmpty)

        if (isWatch && skipWatch && hasBundles) {
          println("SKIP_ASSET_WATCH=true and app/assets/dist exists - not building assets")
          return
        }

        val buildCommand =
          if (isWatch && !skipWatch) "npm run build:watch" else "npm run build"

        println(s"CI=${ci.getOrElse("not set")} - Running: $buildCommand")

        if (isWatch && !skipWatch) {
          // Start watch process in background
          watchProcess = Some(Process(buildCommand, base).run())
          println("BundledAssetBuilder watch process started")
        } else {
          // Run build synchronously
          val exitCode = Process(buildCommand, base).!
          if (exitCode != 0) {
            throw new Exception(
              s"BundledAssetBuilder failed with exit code $exitCode"
            )
          }
          println("BundledAssetBuilder build completed successfully")
        }
      }

      override def afterStopped(): Unit = {
        watchProcess.foreach { process =>
          println("Stopping BundledAssetBuilder watch process...")
          process.destroy()
          watchProcess = None
        }
      }
    }

    BundledAssetBuilderHook
  }
}

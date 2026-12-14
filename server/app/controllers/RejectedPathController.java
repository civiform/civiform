package controllers;

import play.mvc.Controller;
import play.mvc.Result;

/**
 * Turns away request paths that start with a second slash or a backslash. Browsers read "//host"
 * and "/\host" as another host, so no other route should build a redirect from one.
 */
public final class RejectedPathController extends Controller {

  public Result rejected(String path) {
    return notFound();
  }
}

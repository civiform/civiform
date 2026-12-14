package views;

/**
 * List of Thymeleaf layout template HTML files and the relative path from the {@code app/views}
 * folder.
 */
public enum LayoutTemplate {
  ADMIN_LAYOUT("admin/AdminLayout.html"),
  TRANSITIONAL_LAYOUT("admin/TransitionalLayout.html"),
  TRUSTED_INTERMEDIARY_LAYOUT("trustedintermediary/TrustedIntermediaryLayout.html"),
  UNAUTHENTICATED_LAYOUT("shared/UnauthenticatedLayout.html");

  private final String path;

  LayoutTemplate(String path) {
    this.path = path;
  }

  public String getPath() {
    return path;
  }
}

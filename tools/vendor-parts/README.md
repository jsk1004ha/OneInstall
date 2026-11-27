# Vendored library storage

Two large original libraries are stored as binary parts because the upload API could not accept them as individual objects. Gradle settings reconstruct the original byte sequences into `app/libs/` before dependency resolution, checking their pinned SHA-256 digests. The reconstructed files are ignored by Git. All parts are required; do not edit or reorder them. No extra download or signing key is required for this restoration.

- `conscrypt-android-2.5.3.aar` — 5 parts; SHA-256 `551ae4e301c571760d1791e647db6ed1dcb10d34dcae7aa12b67f220f2ce98d1`
- `bcprov-jdk15to18-1.81.jar` — 8 parts; SHA-256 `0ef9c4d9536719aaa1c92a7c694d87981fa9d4d64dd9479cc322a08aebbc651e`

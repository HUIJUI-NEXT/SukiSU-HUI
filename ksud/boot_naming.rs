//! Partition-kind naming for patched image output files.
//!
//! Output artifacts are named after the partition they will be flashed to, so a boot image and an
//! init_boot image can never be confused for one another:
//!
//! ```text
//! init_boot_sukisuhui_20261207_061500.img
//! boot_sukisuhui_20261207_061500.img
//! init_boot_sukisuhui_restore_20261207_061500.img
//! ```
//!
//! Deriving the kind from the resolved path (rather than threading a flag through the caller)
//! keeps a single source of truth: whatever `auto_boot_partition_path` decided is exactly what the
//! file name says.

use std::path::Path;

/// Partition kind for [path], one of `boot`, `init_boot`, `vendor_boot`.
///
/// Falls back to `boot` when the path names none of them, which happens only when the user passed
/// an arbitrary file with `--boot`; the flash target in that case is unknown anyway.
pub fn partition_kind(path: &Path) -> &'static str {
    let name = path
        .file_name()
        .and_then(|n| n.to_str())
        .unwrap_or_default();

    // Longest match first: "init_boot" contains "boot" and must win.
    if name.contains("init_boot") {
        "init_boot"
    } else if name.contains("vendor_boot") {
        "vendor_boot"
    } else if name.contains("boot") {
        "boot"
    } else {
        "boot"
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::path::PathBuf;

    fn kind(s: &str) -> &'static str {
        partition_kind(&PathBuf::from(s))
    }

    #[test]
    fn init_boot_wins_over_boot() {
        assert_eq!(kind("/dev/block/by-name/init_boot"), "init_boot");
        assert_eq!(kind("/dev/block/by-name/init_boot_a"), "init_boot");
        assert_eq!(kind("/tmp/init_boot.img"), "init_boot");
    }

    #[test]
    fn plain_boot() {
        assert_eq!(kind("/dev/block/by-name/boot"), "boot");
        assert_eq!(kind("/dev/block/by-name/boot_a"), "boot");
        assert_eq!(kind("/sdcard/boot.img"), "boot");
    }

    #[test]
    fn vendor_boot() {
        assert_eq!(kind("/dev/block/by-name/vendor_boot"), "vendor_boot");
    }

    #[test]
    fn unknown_path_falls_back_to_boot() {
        assert_eq!(kind("/sdcard/Download/whatever.img"), "boot");
    }
}

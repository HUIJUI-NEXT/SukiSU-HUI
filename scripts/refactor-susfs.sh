#!/system/bin/sh
# One-off refactor: split SuSFSDialogs (233 lines, 14 independent dialog calls) into 4 members.
#
# Safe because the blocks are independent: each dialog call owns its own uiState flags and
# viewModel callbacks, and none reads a value produced by an earlier block.
# Verified afterwards by: brace depth balance + identical count of dialog-invocation lines.
set -eu

cd /data/local/tmp/sukisu-dev/HUI/manager
F=app/src/main/java/com/sukisu/hui/ui/screen/susfs/SuSFSBindings.kt
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

BEFORE=$(grep -cE "^    [A-Z][A-Za-z0-9_]*\(" "$F")
echo "dialog invocations before: $BEFORE"

{
  sed -n '1,14p' "$F"
  cat <<'HEAD'
internal fun SuSFSDialogs(uiState: SuSFSUiState, viewModel: SuSFSViewModel) {
    val context = LocalContext.current
    SuSFSFilterDialogs(uiState, viewModel, context)
    SuSFSPathDialogs(uiState, viewModel, context)
    SuSFSKstatDialogs(uiState, viewModel, context)
    SuSFSConfirmDialogs(uiState, viewModel, context)
}

/** Priority-UID and SUS-path filter pickers plus the slot inspector. */
@RequiresApi(Build.VERSION_CODES.Q)
@Composable
private fun SuSFSFilterDialogs(
    uiState: SuSFSUiState,
    viewModel: SuSFSViewModel,
    context: Context,
) {
HEAD
  sed -n '17,51p' "$F"
  cat <<'HEAD'
}

/** Everything that edits a path: sus-path, app path, kstat path. */
@RequiresApi(Build.VERSION_CODES.Q)
@Composable
private fun SuSFSPathDialogs(
    uiState: SuSFSUiState,
    viewModel: SuSFSViewModel,
    context: Context,
) {
HEAD
  sed -n '52,130p' "$F"
  cat <<'HEAD'
}

/** Kstat statics and numeric fields. */
@RequiresApi(Build.VERSION_CODES.Q)
@Composable
private fun SuSFSKstatDialogs(
    uiState: SuSFSUiState,
    viewModel: SuSFSViewModel,
    context: Context,
) {
HEAD
  sed -n '131,172p' "$F"
  cat <<'HEAD'
}

/** Confirmation dialogs: destructive toggles and wipes. */
@RequiresApi(Build.VERSION_CODES.Q)
@Composable
private fun SuSFSConfirmDialogs(
    uiState: SuSFSUiState,
    viewModel: SuSFSViewModel,
    context: Context,
) {
HEAD
  sed -n '173,246p' "$F"
  echo '}'
  sed -n '248,$p' "$F"
} > "$TMP/new.kt"

# add the Context import right after the Build import
awk '
  /^import android\.os\.Build$/ { print; print "import android.content.Context"; next }
  { print }
' "$TMP/new.kt" > "$F"

AFTER=$(grep -cE "^    [A-Z][A-Za-z0-9_]*\(" "$F")
echo "dialog invocations after:  $AFTER"
echo "--- brace depth ---"
awk -f ../scripts/hui-depth.awk "$F" && echo "balanced"
echo "--- line count ---"
wc -l "$F"

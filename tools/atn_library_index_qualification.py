"""ATN Android concurrency qualification. All generated assets and hooks are diagnostic-only."""
from pathlib import Path
import hashlib
import os
import re
import subprocess
import sys

BASE_REF = "b70764f5edca64aab88d5132ebca9969dfa58e2c"
BASE_APP = "93b16720d2b914fb6bf0f4722a2f53538261d4bf"
CAND_APP = "fa000635124e7af8aa626ddca64f6f0561c1fcb8"
STORE_PATH = "app/src/main/java/space/breixopd/atn/library/LibraryViewModel.kt"
INDEX_PATH = "app/src/main/java/space/breixopd/atn/library/LibraryIndex.kt"
PROBE_PATH = "app/src/debug/java/space/breixopd/atn/library/LibraryRaceProbe.kt"
TEST_PATH = "app/src/androidTest/java/space/breixopd/atn/library/LibraryImportConcurrencyDeviceTest.kt"
BASE_STORE_BLOB = "14e0e826d25aebda0d7182e8f0284b23376025f1"
CAND_INDEX_BLOB = "772d1c8e66096a04023ade6732f3a90b7b89ed9d"
PROBE_SHA256 = "a52f1b979f493a27daa6d4fe2431932288d86a3abce907d88986f32f338cf82d"
TEST_SHA256 = "80f05f3d9d31b445224e455a941107b9777cdfdfca98f91fcf2e43772f5e60b2"
BASE_OVERLAY_SHA256 = "a16749e747ab7bd49e04b5168112162218ca9409d0525c002282eba6c2b8c3a3"
CAND_OVERLAY_SHA256 = "263f98b3c55b3e4179534d7d18e21a81c05f9d827362b471f2bb3a99cdaea040"
PROBE_SOURCE = "package space.breixopd.atn.library\n\n// Disposable debug overlay only. This file is not shipped with the candidate.\ninternal object LibraryRaceProbe {\n    @Volatile var beforeRead: (() -> Unit)? = null\n    @Volatile var afterRead: (() -> Unit)? = null\n}\n"
TEST_SOURCE = "package space.breixopd.atn.library\n\nimport android.app.Application\nimport android.net.Uri\nimport android.util.Log\nimport androidx.lifecycle.viewModelScope\nimport androidx.test.platform.app.InstrumentationRegistry\nimport java.io.File\nimport java.nio.ByteBuffer\nimport java.nio.ByteOrder\nimport java.nio.file.Files\nimport java.security.MessageDigest\nimport java.util.concurrent.CountDownLatch\nimport java.util.concurrent.TimeUnit\nimport java.util.concurrent.atomic.AtomicBoolean\nimport java.util.concurrent.atomic.AtomicInteger\nimport kotlinx.coroutines.Job\nimport kotlinx.coroutines.cancel\nimport kotlinx.coroutines.job\nimport kotlinx.coroutines.joinAll\nimport kotlinx.coroutines.runBlocking\nimport kotlinx.coroutines.withTimeout\nimport kotlinx.serialization.decodeFromString\nimport kotlinx.serialization.json.Json\nimport org.junit.Assert.assertEquals\nimport org.junit.Assert.assertTrue\nimport org.junit.Test\n\nclass LibraryImportConcurrencyDeviceTest {\n    @Test\n    fun twoPickerCallbacksKeepBothLocalCopiesIndexed() {\n        val instrumentation = InstrumentationRegistry.getInstrumentation()\n        val application = instrumentation.targetContext.applicationContext as Application\n        val indexFile = File(application.filesDir, \"library.json\")\n        val copiesDir = File(application.filesDir, \"imports\")\n        check(!indexFile.exists() && copiesDir.listFiles().orEmpty().isEmpty()) {\n            \"Use only a fresh disposable ATN install; an existing Library was not touched.\"\n        }\n\n        val fixtures = Files.createTempDirectory(application.cacheDir.toPath(), \"atn-library-race-\").toFile()\n        val sourceA = File(fixtures, \"generated-a.wav\")\n        val sourceB = File(fixtures, \"generated-b.wav\")\n        sourceA.writeBytes(wav(320))\n        sourceB.writeBytes(wav(960))\n        val originals = listOf(sourceA, sourceB).associateWith(::sha256)\n        val beforeRead = CountDownLatch(2)\n        val allowReads = CountDownLatch(1)\n        val secondRead = CountDownLatch(1)\n        val snapshotsEntered = AtomicInteger()\n        val overlapping = AtomicBoolean(false)\n        var model: LibraryViewModel? = null\n\n        try {\n            instrumentation.runOnMainSync { model = LibraryViewModel(application) }\n            val viewModel = checkNotNull(model)\n            awaitJobs(viewModel.viewModelScope.coroutineContext.job.children.toList())\n            LibraryRaceProbe.beforeRead = {\n                beforeRead.countDown()\n                check(allowReads.await(8, TimeUnit.SECONDS)) { \"Timed out releasing two copied fixtures\" }\n            }\n            LibraryRaceProbe.afterRead = {\n                if (snapshotsEntered.incrementAndGet() == 1) {\n                    overlapping.set(secondRead.await(5, TimeUnit.SECONDS))\n                } else {\n                    secondRead.countDown()\n                }\n            }\n\n            lateinit var jobs: List<Job>\n            instrumentation.runOnMainSync {\n                // Same public calls as two consecutive OpenMultipleDocuments callbacks.\n                viewModel.importUris(listOf(Uri.fromFile(sourceA)))\n                viewModel.importUris(listOf(Uri.fromFile(sourceB)))\n                jobs = viewModel.viewModelScope.coroutineContext.job.children.toList()\n            }\n            assertEquals(\"Two real import jobs\", 2, jobs.size)\n            assertTrue(\"Both synthetic WAVs copied before either index read\", beforeRead.await(8, TimeUnit.SECONDS))\n            allowReads.countDown()\n            awaitJobs(jobs)\n\n            val overlap = \"both_snapshots_before_first_commit=${overlapping.get()} snapshots=${snapshotsEntered.get()}\"\n            Log.i(\"AtnLibraryRace\", overlap)\n            assertEquals(\"Fixture actually reached both commits: $overlap\", 2, snapshotsEntered.get())\n            assertEquals(\"Neither provider original changed\", originals, originals.keys.associateWith(::sha256))\n\n            val copiedFiles = copiesDir.listFiles().orEmpty().filter(File::isFile)\n            assertEquals(\"Both copies physically exist: $overlap\", 2, copiedFiles.size)\n            assertEquals(\"Both copies match their originals\", originals.values.toSet(), copiedFiles.map(::sha256).toSet())\n            val rows = runCatching { Json.decodeFromString<List<ImportedTrack>>(indexFile.readText()) }\n                .getOrElse { throw AssertionError(\"Unreadable Library index: $overlap\", it) }\n            assertEquals(\"Lost a Library index row: $overlap\", 2, rows.size)\n            assertEquals(\"In-memory rows agree with index: $overlap\", rows, viewModel.tracks.value)\n            assertEquals(copiedFiles.map { it.name }.toSet(), rows.map { it.fileName }.toSet())\n        } finally {\n            allowReads.countDown()\n            secondRead.countDown()\n            LibraryRaceProbe.beforeRead = null\n            LibraryRaceProbe.afterRead = null\n            model?.viewModelScope?.cancel()\n            // Only remove the two original fixtures and their own cache directory.\n            sourceA.delete()\n            sourceB.delete()\n            fixtures.delete()\n        }\n    }\n\n    private fun awaitJobs(jobs: List<Job>) = runBlocking { withTimeout(15_000) { jobs.joinAll() } }\n\n    private fun sha256(file: File): String =\n        MessageDigest.getInstance(\"SHA-256\").digest(file.readBytes()).joinToString(\"\") { \"%02x\".format(it) }\n\n    private fun wav(amplitude: Int): ByteArray {\n        val rate = 8_000\n        val samples = 800\n        val data = samples * 2\n        val b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)\n        b.put(\"RIFF\".toByteArray()).putInt(36 + data).put(\"WAVEfmt \".toByteArray())\n            .putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)\n            .put(\"data\".toByteArray()).putInt(data)\n        repeat(samples) { b.putShort((if ((it / 9) % 2 == 0) amplitude else -amplitude).toShort()) }\n        return b.array()\n    }\n}\n"
PRODUCTION_PATHS = ["app/src/main/java/space/breixopd/atn/AtnApp.kt","app/src/main/java/space/breixopd/atn/ui/AtnApp.kt","app/src/main/java/space/breixopd/atn/library/LibraryViewModel.kt","app/src/main/java/space/breixopd/atn/library/LibraryIndex.kt","app/src/test/java/space/breixopd/atn/library/LibraryIndexTest.kt"]

APP = "space.breixopd.atn"
TEST_CLASS = APP + ".library.LibraryImportConcurrencyDeviceTest"
RUNNER = APP + ".test/androidx.test.runner.AndroidJUnitRunner"
RESULTS = Path("emulator-results")

def execute(*args, timeout=30, check=True):
    return subprocess.run(args, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                          encoding="utf-8", errors="replace", timeout=timeout, check=check)

def output(*args):
    return execute(*args).stdout.strip()

def write_file(path, body, expected):
    assert hashlib.sha256(body.encode("utf-8")).hexdigest() == expected, f"Evidence hash mismatch: {path}"
    p = Path(path)
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_text(body, encoding="utf-8")

def exact_tree():
    assert output("git", "rev-parse", "HEAD:app") == CAND_APP, "Staged application tree differs"
    assert output("git", "rev-parse", BASE_REF + ":app") == BASE_APP, "Baseline application tree differs"
    raw = output("git", "diff", "--name-only", BASE_REF, "HEAD", "--", "app").splitlines()
    assert sorted(raw) == sorted(PRODUCTION_PATHS), f"Unexpected production delta: {raw}"
    assert not output("git", "status", "--porcelain", "--", "app/src"), "Checkout must start unmodified"
    assert not Path(PROBE_PATH).exists() and not Path(TEST_PATH).exists(), "Debug hooks must not be checked in"
    print("Exact unchanged candidate and baseline trees verified; no checked-in diagnostic hooks.", flush=True)

def prepare(stage):
    assert output("git", "rev-parse", "HEAD:app") == CAND_APP
    if stage == "baseline":
        new_paths = {INDEX_PATH, PRODUCTION_PATHS[-1]}
        for path in PRODUCTION_PATHS:
            if path in new_paths:
                old = execute("git", "cat-file", "-e", BASE_REF + ":" + path, check=False)
                assert old.returncode != 0, f"Baseline unexpectedly includes {path}"
                Path(path).unlink()
            else:
                Path(path).write_bytes(subprocess.check_output(["git", "show", BASE_REF + ":" + path], timeout=15))
        path, expected, digest = STORE_PATH, BASE_STORE_BLOB, BASE_OVERLAY_SHA256
        anchor = ("                val updated = (imported + _tracks.value).distinctBy { it.fileName }\n"
                  "                _tracks.value = updated")
        replaced = ("                LibraryRaceProbe.beforeRead?.invoke()\n"
                    "                val updated = (imported + _tracks.value).distinctBy { it.fileName }\n"
                    "                LibraryRaceProbe.afterRead?.invoke()\n"
                    "                _tracks.value = updated")
    elif stage == "candidate":
        path, expected, digest = INDEX_PATH, CAND_INDEX_BLOB, CAND_OVERLAY_SHA256
        anchor = ("        mutation.withLock {\n"
                  "            commit((copies + current()).distinctBy { it.fileName })\n"
                  "        }")
        replaced = ("        LibraryRaceProbe.beforeRead?.invoke()\n"
                    "        mutation.withLock {\n"
                    "            val updated = (copies + current()).distinctBy { it.fileName }\n"
                    "            LibraryRaceProbe.afterRead?.invoke()\n"
                    "            commit(updated)\n"
                    "        }")
    else:
        raise ValueError(stage)
    assert output("git", "hash-object", path) == expected, f"Unexpected production bytes: {path}"
    src = Path(path).read_text(encoding="utf-8")
    assert src.count(anchor) == 1, f"Expected one exact scheduling anchor: {path}"
    write_file(path, src.replace(anchor, replaced, 1), digest)
    write_file(PROBE_PATH, PROBE_SOURCE, PROBE_SHA256)
    write_file(TEST_PATH, TEST_SOURCE, TEST_SHA256)
    print(f"Installed only disposable {stage} scheduling overlay and synthetic instrumentation.", flush=True)

def test_version(stage):
    tmp = Path(os.environ["RUNNER_TEMP"])
    adb = ("adb",)
    for extra, file in [((), tmp / f"atn-{stage}.apk"), (("-t",), tmp / f"atn-{stage}-androidTest.apk")]:
        print(execute(*adb, "install", "-r", *extra, str(file), timeout=120).stdout, flush=True)
    clear = output(*adb, "shell", "pm", "clear", APP)
    assert clear == "Success", f"Only a clean disposable {stage} app may be tested: {clear}"
    output(*adb, "logcat", "-c")
    test = execute(*adb, "shell", "am", "instrument", "-w", "-r", "-e", "class", TEST_CLASS, RUNNER,
                   timeout=100, check=False).stdout
    trace = output(*adb, "logcat", "-d", "-s", "AtnLibraryRace:I")
    (RESULTS / f"{stage}-instrumentation.txt").write_text(test, encoding="utf-8")
    (RESULTS / f"{stage}-race.log").write_text(trace + "\n", encoding="utf-8")
    print(test, flush=True)
    print(trace, flush=True)
    assert f"class={TEST_CLASS}" in test, f"{stage}: real fixture did not launch"
    if stage == "baseline":
        assert "both_snapshots_before_first_commit=true snapshots=2" in trace, "Baseline did not reproduce the interleave"
        assert re.search(r"Lost a Library index row|Unreadable Library index|In-memory rows agree with index", test), \
            "Baseline failed for the wrong reason, or passed"
        assert "FAILURES!!!" in test, "Baseline should fail the persistence invariant after validated copies"
        print("CONFIRMED NEGATIVE CONTROL: unchanged commit lost an indexed synthetic row or its index.", flush=True)
    else:
        assert "both_snapshots_before_first_commit=false snapshots=2" in trace, "Candidate did not prove serialization"
        assert re.search(r"^OK \(1 test\)$", test, re.M), "Candidate did not pass the two-import invariant"
        assert "FAILURES!!!" not in test and "INSTRUMENTATION_FAILED" not in test
        print("CONFIRMED FIX: both unchanged originals and both byte-identical indexed copies survived.", flush=True)

if __name__ == "__main__":
    mode = sys.argv[1]
    if mode == "exact":
        exact_tree()
    elif mode == "exercise":
        RESULTS.mkdir(exist_ok=True)
        test_version("baseline")
        test_version("candidate")
    else:
        prepare(mode)

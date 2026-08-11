package com.example.vehiclerfidtracker

import android.app.PendingIntent
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.example.vehiclerfidtracker.databinding.ActivityAddEntryBinding
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.launch
import java.io.File

class AddEntryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAddEntryBinding
    private lateinit var db: AppDatabase
    private var nfcAdapter: NfcAdapter? = null
    private var lastSource = "MANUAL"
    private var currentPhotoPath: String? = null
    private var currentPhotoUri: Uri? = null

    private val takePictureLauncher =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
            if (success) {
                showPreview()
                runOcrOnCapturedPhoto()
            } else {
                binding.scanStatus.text = "Photo not captured — you can try again or type the plate manually."
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAddEntryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        db = AppDatabase.getInstance(this)
        nfcAdapter = NfcAdapter.getDefaultAdapter(this)

        // Default direction; gets overridden by suggestDirection() once we know the plate
        binding.directionToggle.check(R.id.buttonIn)
        binding.directionHint.text = "Select IN or OUT, or scan a plate below for a suggestion."

        binding.buttonScanPlate.setOnClickListener { startPlateScan() }

        // Covers a manually typed plate too, not just a camera scan
        binding.inputVehicleNumber.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) suggestDirection()
        }

        // Most external Bluetooth/USB RFID readers ("wedge" readers) act like a keyboard:
        // they just type the card number into whatever field has focus. A plain EditText
        // covers those with zero extra code -- this just labels that input as manual/external.
        binding.inputRfidCode.setOnEditorActionListener { _, _, _ ->
            lastSource = "MANUAL"
            true
        }

        val scannedUid = intent.getStringExtra(EXTRA_SCANNED_RFID)
        if (scannedUid != null) {
            binding.inputRfidCode.setText(scannedUid)
            lastSource = "NFC_SCAN"
            binding.scanStatus.text = "NFC card scanned ✓  UID: $scannedUid"
        } else if (nfcAdapter == null) {
            binding.scanStatus.text = "No NFC on this device — use the plate scan below, or type details manually."
        } else {
            binding.scanStatus.text = "Tap an NFC card anytime, or use the plate scan below."
        }

        binding.buttonSave.setOnClickListener { save() }
    }

    override fun onResume() {
        super.onResume()
        nfcAdapter?.let { adapter ->
            val intent = Intent(this, javaClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_MUTABLE else 0
            val pendingIntent = PendingIntent.getActivity(this, 0, intent, flags)
            adapter.enableForegroundDispatch(this, pendingIntent, null, null)
        }
    }

    override fun onPause() {
        super.onPause()
        nfcAdapter?.disableForegroundDispatch(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action != NfcAdapter.ACTION_TAG_DISCOVERED &&
            intent.action != NfcAdapter.ACTION_TECH_DISCOVERED &&
            intent.action != NfcAdapter.ACTION_NDEF_DISCOVERED) return

        val tag: Tag? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
        }
        val uid = tag?.id?.joinToString("") { String.format("%02X", it) } ?: return
        binding.inputRfidCode.setText(uid)
        lastSource = "NFC_SCAN"
        binding.scanStatus.text = "NFC card scanned ✓  UID: $uid"
    }

    // ---------- Plate photo scan ----------

    private fun startPlateScan() {
        try {
            val photoFile = createImageFile()
            currentPhotoPath = photoFile.absolutePath
            val photoUri = FileProvider.getUriForFile(this, "$packageName.fileprovider", photoFile)
            currentPhotoUri = photoUri
            binding.scanStatus.text = "Opening camera…"
            takePictureLauncher.launch(photoUri)
        } catch (e: Exception) {
            binding.scanStatus.text = "Couldn't open the camera on this device — type the plate manually."
        }
    }

    private fun createImageFile(): File {
        val dir = File(getExternalFilesDir(null), "plate_photos")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "plate_${System.currentTimeMillis()}.jpg")
    }

    private fun showPreview() {
        val path = currentPhotoPath ?: return
        // Downsample so a big camera photo doesn't hog memory just for a small thumbnail
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (bounds.outWidth / sample > 1000) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = BitmapFactory.decodeFile(path, opts)
        binding.imagePreview.setImageBitmap(bitmap)
        binding.imagePreview.visibility = View.VISIBLE
    }

    private fun runOcrOnCapturedPhoto() {
        val uri = currentPhotoUri ?: return
        binding.scanStatus.text = "Reading the plate…"
        try {
            val image = InputImage.fromFilePath(this, uri)
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            recognizer.process(image)
                .addOnSuccessListener { visionText -> onPlateTextRecognized(visionText.text) }
                .addOnFailureListener {
                    binding.scanStatus.text = "Couldn't read the plate clearly — check the photo above and type/edit the number below."
                }
        } catch (e: Exception) {
            binding.scanStatus.text = "Couldn't read the plate — type it manually below."
        }
    }

    private fun onPlateTextRecognized(rawText: String) {
        val candidate = extractPlateCandidate(rawText)
        if (candidate.isNullOrBlank()) {
            binding.scanStatus.text = "Couldn't find a clear plate number in the photo — check it above and type/edit below."
            return
        }
        binding.inputVehicleNumber.setText(candidate)
        lastSource = "PLATE_SCAN"
        binding.scanStatus.text = "Plate read as: $candidate — edit below if it's wrong."
        suggestDirection()
    }

    /** Picks the most plate-like token out of everything the OCR engine found in the photo. */
    private fun extractPlateCandidate(rawText: String): String? {
        val candidates = rawText.lines()
            .flatMap { it.split(Regex("\\s+")) }
            .map { it.uppercase().replace(Regex("[^A-Z0-9]"), "") }
            .filter { it.length in 4..10 && it.any { c -> c.isDigit() } && it.any { c -> c.isLetter() } }
        return candidates.maxByOrNull { it.length }
            ?: rawText.uppercase().replace(Regex("[^A-Z0-9]"), "").takeIf { it.length in 4..10 }
    }

    // ---------- IN / OUT suggestion ----------

    private fun suggestDirection() {
        val plate = binding.inputVehicleNumber.text.toString().trim()
        if (plate.isEmpty()) return
        val norm = VehicleEntry.normalizePlate(plate)
        lifecycleScope.launch {
            val latest = db.vehicleDao().getLatestByPlate(norm) ?: db.vehicleDao().findClosestByPlate(norm)
            if (latest == null) {
                setDirection("IN")
                binding.directionHint.text = "No previous record for this plate — defaulting to IN. Tap to change."
            } else {
                val suggested = if (latest.direction == "IN") "OUT" else "IN"
                setDirection(suggested)
                val when_ = DateFormat.format("MMM d, HH:mm", latest.timestamp)
                binding.directionHint.text = "Last seen: ${latest.direction} at $when_ — suggesting $suggested. Tap to change."
            }
        }
    }

    private fun setDirection(direction: String) {
        binding.directionToggle.check(if (direction == "IN") R.id.buttonIn else R.id.buttonOut)
    }

    // ---------- Save ----------

    private fun save() {
        val rfid = binding.inputRfidCode.text.toString().trim()
        val vehicleNo = binding.inputVehicleNumber.text.toString().trim()
        val owner = binding.inputOwnerName.text.toString().trim()
        val notes = binding.inputNotes.text.toString().trim()

        if (vehicleNo.isEmpty()) {
            binding.inputVehicleNumber.error = "Required — scan the plate or type it"
            return
        }

        val direction = if (binding.directionToggle.checkedButtonId == R.id.buttonIn) "IN" else "OUT"

        lifecycleScope.launch {
            db.vehicleDao().insert(
                VehicleEntry(
                    rfidCode = rfid,
                    vehicleNumber = vehicleNo,
                    vehicleNumberNormalized = VehicleEntry.normalizePlate(vehicleNo),
                    ownerName = owner,
                    notes = notes,
                    direction = direction,
                    source = lastSource,
                    photoPath = currentPhotoPath
                )
            )
            Toast.makeText(this@AddEntryActivity, "Saved ($direction)", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    companion object {
        const val EXTRA_SCANNED_RFID = "extra_scanned_rfid"
    }
}

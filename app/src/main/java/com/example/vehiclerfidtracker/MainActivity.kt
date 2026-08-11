package com.example.vehiclerfidtracker

import android.app.PendingIntent
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.vehiclerfidtracker.databinding.ActivityMainBinding
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var adapter: VehicleAdapter
    private var nfcAdapter: NfcAdapter? = null
    private lateinit var db: AppDatabase

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        db = AppDatabase.getInstance(this)
        nfcAdapter = NfcAdapter.getDefaultAdapter(this) // null on devices with no NFC chip -- handled gracefully

        adapter = VehicleAdapter(onLongClick = { entry -> confirmDelete(entry) })
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter

        db.vehicleDao().getAll().observe(this) { list ->
            adapter.submitList(list)
            binding.emptyState.visibility = if (list.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
        }

        binding.searchInput.addTextChangedListener(afterTextChanged = { text ->
            val q = text?.toString().orEmpty()
            val liveData = if (q.isBlank()) db.vehicleDao().getAll() else db.vehicleDao().search(q)
            liveData.observe(this) { list ->
                adapter.submitList(list)
                binding.emptyState.visibility = if (list.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
            }
        })

        // FAB opens the manual-entry / scan-entry form
        binding.fabAdd.setOnClickListener {
            startActivity(Intent(this, AddEntryActivity::class.java))
        }

        if (nfcAdapter == null) {
            binding.nfcStatus.text = "Tap + to scan a number plate photo, or enter a vehicle manually."
        } else if (nfcAdapter?.isEnabled == false) {
            binding.nfcStatus.text = "NFC is off. Tap + to scan a plate photo, or enter manually."
        } else {
            binding.nfcStatus.text = "Tap an NFC card, or tap + to scan a plate photo or enter manually."
        }

        handleNfcIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // Foreground dispatch lets THIS activity grab NFC taps while it's on screen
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
        handleNfcIntent(intent)
    }

    /** A scanned card from the main list screen jumps straight into the add-entry form, prefilled. */
    private fun handleNfcIntent(intent: Intent?) {
        if (intent?.action != NfcAdapter.ACTION_TAG_DISCOVERED &&
            intent?.action != NfcAdapter.ACTION_TECH_DISCOVERED &&
            intent?.action != NfcAdapter.ACTION_NDEF_DISCOVERED) return

        val tag: Tag? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
        }
        val uid = tag?.id?.joinToString("") { String.format("%02X", it) } ?: return

        val prefill = Intent(this, AddEntryActivity::class.java)
        prefill.putExtra(AddEntryActivity.EXTRA_SCANNED_RFID, uid)
        startActivity(prefill)
    }

    private fun confirmDelete(entry: VehicleEntry) {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Delete entry?")
            .setMessage("${entry.vehicleNumber} (${entry.rfidCode})")
            .setPositiveButton("Delete") { _, _ ->
                lifecycleScope.launch { db.vehicleDao().delete(entry) }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}

// small helper so we can use addTextChangedListener(afterTextChanged = {...}) without the ktx-widget artifact
private fun android.widget.EditText.addTextChangedListener(afterTextChanged: (CharSequence?) -> Unit) {
    this.addTextChangedListener(object : android.text.TextWatcher {
        override fun afterTextChanged(s: android.text.Editable?) = afterTextChanged(s)
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
    })
}

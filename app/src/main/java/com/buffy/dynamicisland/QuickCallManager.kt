package com.buffy.dynamicisland

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/** Up to four favourite contacts for the quick call bar. */
object QuickCallManager {

    private const val TAG = "QuickCall"
    private const val FILE = "quick_contacts"
    private const val KEY = "contacts"

    data class Contact(
        val name: String,
        val number: String,
        val photo: String?,
        val whatsapp: Boolean
    )

    fun contacts(context: Context): List<Contact> {
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                Contact(
                    name = item.optString("name"),
                    number = item.optString("number"),
                    photo = item.optString("photo").ifEmpty { null },
                    whatsapp = item.optBoolean("whatsapp", false)
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Read failed: ${e.message}")
            emptyList()
        }
    }

    fun save(context: Context, list: List<Contact>) {
        val array = JSONArray()
        for (contact in list.take(4)) {
            array.put(
                JSONObject().apply {
                    put("name", contact.name)
                    put("number", contact.number)
                    put("photo", contact.photo ?: "")
                    put("whatsapp", contact.whatsapp)
                }
            )
        }
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putString(KEY, array.toString()).apply()
    }

    fun add(context: Context, contact: Contact): Boolean {
        val list = contacts(context).toMutableList()
        if (list.size >= 4) return false
        list.removeAll { it.number == contact.number }
        if (list.size >= 4) return false
        list.add(contact)
        save(context, list)
        return true
    }

    fun remove(context: Context, index: Int) {
        val list = contacts(context).toMutableList()
        if (index in list.indices) {
            list.removeAt(index)
            save(context, list)
        }
    }

    fun avatar(context: Context, contact: Contact): Bitmap? {
        val photo = contact.photo ?: return null
        return try {
            val stream = context.contentResolver.openInputStream(Uri.parse(photo)) ?: return null
            val bitmap = BitmapFactory.decodeStream(stream)
            stream.close()
            bitmap
        } catch (e: Exception) {
            null
        }
    }

    fun call(context: Context, contact: Contact) {
        val digits = contact.number.filter { it.isDigit() || it == '+' }
        if (digits.isEmpty()) return

        // WhatsApp has no public call intent. This opens the chat with the contact.
        if (contact.whatsapp) {
            val url = "https://wa.me/${digits.filter { it.isDigit() }}"
            if (start(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage("com.whatsapp"))) return
            if (start(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage("com.whatsapp.w4b"))) return
        }

        if (start(context, Intent(Intent.ACTION_CALL, Uri.parse("tel:$digits")))) return
        start(context, Intent(Intent.ACTION_DIAL, Uri.parse("tel:$digits")))
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (e: Exception) {
        Log.w(TAG, "Call start failed: ${e.message}")
        false
    }
}

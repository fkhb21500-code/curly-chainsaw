package com.hajal.water

import android.net.Uri
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

class AuthException : Exception("انتهت صلاحية الدخول")

/** index = رقم الصف (يبدأ من 0)، cells = القيم المعروضة، formulas = الصيغ الأصلية */
data class SheetRow(val index: Int, val cells: List<String>, val formulas: List<String>)

object SheetsApi {
    const val ID = "1NQSOLUodk5IPgS03a4ByF6y5vEBjitNaD9aisw48qIM"
    const val SCOPE = "https://www.googleapis.com/auth/spreadsheets"
    private const val BASE = "https://sheets.googleapis.com/v4/spreadsheets/$ID"

    private val http = OkHttpClient()
    private val JSON = "application/json; charset=utf-8".toMediaType()

    private fun send(builder: Request.Builder, token: String): String {
        val req = builder.header("Authorization", "Bearer $token").build()
        http.newCall(req).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (r.code == 401) throw AuthException()
            if (!r.isSuccessful) throw IOException("خطأ ${r.code}: ${body.take(300)}")
            return body
        }
    }

    private fun quoted(tab: String) = "'" + tab.replace("'", "''") + "'"

    fun colName(index: Int): String {
        var n = index
        var s = ""
        do {
            s = "${'A' + n % 26}$s"
            n = n / 26 - 1
        } while (n >= 0)
        return s
    }

    /** أسماء التبويبات (كل تبويب = نافذة) */
    fun tabs(token: String): List<String> {
        val j = JSONObject(send(Request.Builder().url("$BASE?fields=sheets.properties.title"), token))
        val arr = j.getJSONArray("sheets")
        return (0 until arr.length()).map {
            arr.getJSONObject(it).getJSONObject("properties").getString("title")
        }
    }

    private fun grid(tab: String, token: String, render: String): List<List<String>> {
        val url = "$BASE/values/${Uri.encode(quoted(tab))}?valueRenderOption=$render"
        val j = JSONObject(send(Request.Builder().url(url), token))
        val vals = j.optJSONArray("values") ?: JSONArray()
        return (0 until vals.length()).map { i ->
            val r = vals.getJSONArray(i)
            (0 until r.length()).map { c ->
                val v = r.opt(c)
                if (v == null || v == JSONObject.NULL) "" else v.toString()
            }
        }
    }

    fun rows(tab: String, token: String): List<SheetRow> {
        val shown = grid(tab, token, "FORMATTED_VALUE")
        val formulas = grid(tab, token, "FORMULA")
        return shown.mapIndexedNotNull { i, cells ->
            if (cells.all { it.isBlank() }) null
            else SheetRow(i, cells, formulas.getOrNull(i) ?: emptyList())
        }
    }

    /** changes = (رقم الصف، رقم العمود، القيمة الجديدة) */
    fun update(tab: String, changes: List<Triple<Int, Int, String>>, token: String) {
        val data = JSONArray()
        changes.forEach { (r, c, v) ->
            data.put(
                JSONObject()
                    .put("range", "${quoted(tab)}!${colName(c)}${r + 1}")
                    .put("values", JSONArray().put(JSONArray().put(v)))
            )
        }
        val body = JSONObject().put("valueInputOption", "USER_ENTERED").put("data", data)
        send(
            Request.Builder().url("$BASE/values:batchUpdate")
                .post(body.toString().toRequestBody(JSON)),
            token
        )
    }
}

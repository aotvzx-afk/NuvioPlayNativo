package com.nuvio.play

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * NUVIO AUTOGOL — Background App Wake Engine (dono, 2026-12-20).
 *
 * O usuario programa um jogo na aba FUTEBOL e fecha o app.
 * O agendamento vive no AlarmManager do Android (RTC_WAKEUP),
 * nao em setTimeout/WebView/servico aberto. Na hora, o
 * receiver acorda, valida o agendamento persistido e pede a
 * abertura da Activity principal com o canal programado.
 *
 * Sem contornar o Android: nada de overlay, acessibilidade,
 * permissao oculta ou Full Screen Intent de entretenimento.
 * Se o sistema bloquear a abertura em segundo plano (regra
 * normal do Android 10+), fica uma notificacao de alta
 * prioridade com a acao "ASSISTIR AGORA" que abre direto no
 * canal. Abertura automatica plena acontece quando o sistema
 * autoriza: app como launcher padrao, device owner/quiosque
 * ou autostart do fabricante.
 *
 * Nenhuma credencial/URL de lista e guardada: so id do
 * agendamento, horario, identidade estavel do canal (id +
 * nome) e titulo do jogo. A lista continua resolvida pelo
 * login MAC de sempre dentro do aplicativo.
 */
data class AutoGolSchedule(
    val id: String,
    val triggerAtMs: Long,
    val channelId: String,
    val channelName: String,
    val title: String,
    val active: Boolean = true
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("triggerAtMs", triggerAtMs)
        .put("channelId", channelId)
        .put("channelName", channelName)
        .put("title", title)
        .put("active", active)

    companion object {
        fun fromJson(obj: JSONObject): AutoGolSchedule? {
            val id = obj.optString("id")
            val channelId = obj.optString("channelId")
            val trigger = obj.optLong("triggerAtMs")
            if (id.isBlank() || channelId.isBlank() ||
                trigger <= 0L) return null
            return AutoGolSchedule(
                id = id,
                triggerAtMs = trigger,
                channelId = channelId,
                channelName = obj.optString("channelName"),
                title = obj.optString("title"),
                active = obj.optBoolean("active", true)
            )
        }
    }
}

object AutoGolStore {
    private const val PREFS = "nuvio-autogol"
    private const val KEY = "schedules"
    const val MAX_SCHEDULES = 32

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun all(context: Context): List<AutoGolSchedule> {
        val raw = prefs(context).getString(KEY, "[]") ?: "[]"
        val list = mutableListOf<AutoGolSchedule>()
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                AutoGolSchedule.fromJson(array.optJSONObject(i)
                    ?: continue)?.let { list.add(it) }
            }
        } catch (e: Exception) {
            Log.w("AutoGol", "store ilegivel: ${e.message}")
        }
        return list
    }

    @Synchronized
    fun save(context: Context, schedules: List<AutoGolSchedule>) {
        val array = JSONArray()
        schedules.take(MAX_SCHEDULES).forEach {
            array.put(it.toJson())
        }
        prefs(context).edit().putString(KEY, array.toString())
            .apply()
    }

    @Synchronized
    fun put(context: Context, schedule: AutoGolSchedule) {
        val next = all(context)
            .filter { it.id != schedule.id } + schedule
        save(context, next.sortedBy { it.triggerAtMs })
    }

    @Synchronized
    fun remove(context: Context, id: String) {
        save(context, all(context).filter { it.id != id })
    }

    fun find(context: Context, id: String): AutoGolSchedule? =
        all(context).firstOrNull { it.id == id }
}

object AutoGolAlarmManager {
    const val ACTION_WAKE = "com.nuvio.play.AUTOGOL_WAKE"
    const val EXTRA_SCHEDULE_ID = "autogol_schedule_id"
    const val EXTRA_CHANNEL_ID = "autogol_channel_id"
    const val EXTRA_CHANNEL_NAME = "autogol_channel_name"
    const val EXTRA_TITLE = "autogol_title"

    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        val alarms = context.getSystemService(Context.ALARM_SERVICE)
            as AlarmManager
        return alarms.canScheduleExactAlarms()
    }

    private fun pendingIntent(
        context: Context, schedule: AutoGolSchedule
    ): PendingIntent {
        val intent = Intent(context, AutoGolWakeReceiver::class.java)
            .setAction(ACTION_WAKE)
            .putExtra(EXTRA_SCHEDULE_ID, schedule.id)
        // requestCode estavel por agendamento: reagendar o
        // mesmo jogo substitui o alarme, nunca duplica.
        return PendingIntent.getBroadcast(
            context, schedule.id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE)
    }

    /**
     * Agenda (ou reagenda) no AlarmManager. Retorna
     * "exact", "inexact" (sem permissao de alarme exato:
     * setAndAllowWhileIdle, pode atrasar alguns minutos) ou
     * "past" (horario ja passou).
     */
    fun schedule(
        context: Context, schedule: AutoGolSchedule
    ): String {
        if (schedule.triggerAtMs <= System.currentTimeMillis()) {
            return "past"
        }
        AutoGolStore.put(context, schedule)
        val alarms = context.getSystemService(Context.ALARM_SERVICE)
            as AlarmManager
        val pending = pendingIntent(context, schedule)
        return try {
            if (canScheduleExact(context) &&
                Build.VERSION.SDK_INT >= 23) {
                alarms.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    schedule.triggerAtMs, pending)
                "exact"
            } else if (Build.VERSION.SDK_INT >= 23) {
                alarms.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    schedule.triggerAtMs, pending)
                "inexact"
            } else {
                alarms.setExact(
                    AlarmManager.RTC_WAKEUP,
                    schedule.triggerAtMs, pending)
                "exact"
            }
        } catch (e: SecurityException) {
            // Permissao revogada entre a checagem e o agendamento:
            // cai para o modo inexato, sem quebrar o app.
            Log.w("AutoGol", "exact negado: ${e.message}")
            try {
                if (Build.VERSION.SDK_INT >= 23) {
                    alarms.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        schedule.triggerAtMs, pending)
                } else {
                    alarms.set(AlarmManager.RTC_WAKEUP,
                        schedule.triggerAtMs, pending)
                }
                "inexact"
            } catch (e2: Exception) {
                Log.w("AutoGol", "agendar falhou: ${e2.message}")
                "error"
            }
        }
    }

    fun cancel(context: Context, id: String) {
        val existing = AutoGolStore.find(context, id)
        AutoGolStore.remove(context, id)
        if (existing != null) {
            val alarms = context.getSystemService(
                Context.ALARM_SERVICE) as AlarmManager
            alarms.cancel(pendingIntent(context, existing))
        }
    }

    /**
     * Reagenda tudo que continua ativo e no futuro; limpa o
     * que venceu ha mais de 3h (jogo ja acabou). Chamado no
     * boot, mudanca de relogio/fuso e abertura do app.
     * Forcar parada apaga alarmes por regra do Android: so
     * volta quando o usuario abrir o app de novo.
     */
    fun rescheduleAll(context: Context) {
        val now = System.currentTimeMillis()
        val kept = mutableListOf<AutoGolSchedule>()
        AutoGolStore.all(context).forEach { schedule ->
            when {
                !schedule.active -> Unit
                schedule.triggerAtMs > now -> {
                    kept.add(schedule)
                    schedule(context, schedule)
                }
                now - schedule.triggerAtMs < 3 * 3600_000L -> {
                    // Venceu com o aparelho desligado/fora:
                    // entrega agora pela notificacao/abertura.
                    kept.add(schedule)
                    AutoGolLaunchController.launch(
                        context, schedule)
                    AutoGolStore.remove(context, schedule.id)
                }
                else -> Unit // velho demais: descarta
            }
        }
        AutoGolStore.save(
            context, kept.filter {
                AutoGolStore.find(context, it.id) != null
            })
    }
}

object AutoGolLaunchController {
    private const val CHANNEL_ID = "nuvio-autogol"
    private const val NOTIFICATION_BASE = 77000

    fun launchIntent(
        context: Context, schedule: AutoGolSchedule
    ): Intent = Intent(context, SiteActivity::class.java)
        .setAction(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_LAUNCHER)
        .addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .putExtra(AutoGolAlarmManager.EXTRA_SCHEDULE_ID,
            schedule.id)
        .putExtra(AutoGolAlarmManager.EXTRA_CHANNEL_ID,
            schedule.channelId)
        .putExtra(AutoGolAlarmManager.EXTRA_CHANNEL_NAME,
            schedule.channelName)
        .putExtra(AutoGolAlarmManager.EXTRA_TITLE,
            schedule.title)

    /** App e o launcher padrao (home) do aparelho? */
    fun isDefaultLauncher(context: Context): Boolean {
        return try {
            val home = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
            val resolved = context.packageManager
                .resolveActivity(home,
                    PackageManager.MATCH_DEFAULT_ONLY)
            resolved?.activityInfo?.packageName ==
                context.packageName
        } catch (e: Exception) { false }
    }

    fun isDeviceOwner(context: Context): Boolean {
        return try {
            val policy = context.getSystemService(
                Context.DEVICE_POLICY_SERVICE)
                as DevicePolicyManager
            policy.isDeviceOwnerApp(context.packageName)
        } catch (e: Exception) { false }
    }

    /**
     * Tenta abrir o app direto no canal e sempre deixa a
     * notificacao com ASSISTIR AGORA como caminho garantido.
     * Em Android 10+, abertura em segundo plano sem
     * autorizacao (launcher/device owner) e bloqueada pelo
     * sistema sem erro visivel: a notificacao cobre esse
     * caso, sem truque nenhum.
     */
    fun launch(context: Context, schedule: AutoGolSchedule) {
        notify(context, schedule)
        val authorized = isDefaultLauncher(context) ||
            isDeviceOwner(context) ||
            Build.VERSION.SDK_INT < 29
        try {
            context.startActivity(launchIntent(context, schedule))
            Log.i("AutoGol",
                "abertura solicitada id=${schedule.id} " +
                    "autorizada=$authorized")
        } catch (e: Exception) {
            Log.w("AutoGol",
                "abertura bloqueada: ${e.message}")
        }
    }

    fun notify(context: Context, schedule: AutoGolSchedule) {
        val manager = context.getSystemService(
            Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID, "AutoGol — jogo programado",
                NotificationManager.IMPORTANCE_HIGH)
            channel.description =
                "Abre o canal do jogo que voce programou"
            manager.createNotificationChannel(channel)
        }
        val open = PendingIntent.getActivity(
            context, schedule.id.hashCode(),
            launchIntent(context, schedule),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE)
        val title = schedule.title.ifBlank { "Jogo programado" }
        val text = if (schedule.channelName.isNotBlank()) {
            "Começando agora em ${schedule.channelName}"
        } else "Começando agora no Nuvio Play"
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }
        val notification = builder
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(Notification.CATEGORY_EVENT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(
                Notification.Action.Builder(
                    null, "ASSISTIR AGORA", open).build())
            .build()
        try {
            manager.notify(
                NOTIFICATION_BASE +
                    (schedule.id.hashCode() and 0x3FF),
                notification)
        } catch (e: Exception) {
            Log.w("AutoGol", "notificar falhou: ${e.message}")
        }
    }

    fun dismiss(context: Context, scheduleId: String) {
        try {
            val manager = context.getSystemService(
                Context.NOTIFICATION_SERVICE)
                as NotificationManager
            manager.cancel(NOTIFICATION_BASE +
                (scheduleId.hashCode() and 0x3FF))
        } catch (e: Exception) { }
    }
}

/** Recebe o alarme mesmo com o processo encerrado. */
class AutoGolWakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(
            AutoGolAlarmManager.EXTRA_SCHEDULE_ID) ?: return
        val schedule = AutoGolStore.find(context, id) ?: run {
            Log.w("AutoGol", "alarme sem agendamento id=$id")
            return
        }
        if (!schedule.active || schedule.channelId.isBlank()) {
            AutoGolStore.remove(context, id)
            return
        }
        // Consome antes de abrir: um segundo disparo (relogio,
        // boot) nao reabre o mesmo jogo.
        AutoGolStore.remove(context, id)
        AutoGolLaunchController.launch(context, schedule)
    }
}

/** Reagenda apos boot, troca de relogio e de fuso. */
class AutoGolBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED" ->
                AutoGolAlarmManager.rescheduleAll(context)
        }
    }
}

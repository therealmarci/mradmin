package at.marcelr.mradmin.command;

import at.marcelr.mradmin.MRAdmin;
import at.marcelr.mradmin.Messages;
import at.marcelr.mradmin.Perms;
import at.marcelr.mradmin.Texts;
import at.marcelr.mradmin.backup.BackupConfig;
import at.marcelr.mradmin.backup.BackupIndex;
import at.marcelr.mradmin.backup.BackupManager;
import org.bukkit.command.CommandSender;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed;

/**
 * {@code /mradmin backup [status|list|run <job>|cancel]} - the backups in the game and the console; setting them up
 * is done in the web interface (Server -> Backups).
 */
final class BackupCommand {

    private final MRAdmin plugin;

    BackupCommand(MRAdmin plugin) {
        this.plugin = plugin;
    }

    private Messages messages() {
        return plugin.messages();
    }

    void handle(CommandSender sender, String[] args) {
        String sub = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "status";
        BackupManager backups = plugin.backups();
        switch (sub) {
            case "run", "start" -> {
                if (!check(sender, Perms.BACKUP_RUN)) {
                    return;
                }
                if (args.length < 3) {
                    messages().send(sender, "backup-usage");
                    return;
                }
                String job = args[2].toLowerCase(Locale.ROOT);
                if (!backups.config().jobs().containsKey(job)) {
                    messages().send(sender, "backup-unknown-job", unparsed("job", job),
                            unparsed("jobs", String.join(", ", backups.config().jobs().keySet())));
                } else if (backups.run(job, "manual", sender.getName())) {
                    messages().send(sender, "backup-started", unparsed("job", backups.config().jobs().get(job).name()));
                } else {
                    messages().send(sender, "backup-already");
                }
            }
            case "cancel", "abbrechen" -> {
                if (!check(sender, Perms.BACKUP_RUN)) {
                    return;
                }
                messages().send(sender, backups.cancel() ? "backup-cancelled" : "backup-none-running");
            }
            case "list", "liste" -> {
                if (!check(sender, Perms.BACKUP_VIEW)) {
                    return;
                }
                List<BackupIndex.Backup> all = backups.index().all();
                if (all.isEmpty()) {
                    messages().send(sender, "backup-list-empty");
                    return;
                }
                messages().send(sender, "backup-list-header", unparsed("count", String.valueOf(all.size())));
                for (BackupIndex.Backup b : all.subList(0, Math.min(10, all.size()))) {
                    List<String> where = new ArrayList<>();
                    for (String t : b.copies().keySet()) {
                        BackupConfig.Target target = backups.config().targets().get(t);
                        where.add(target == null ? t : target.name());
                    }
                    messages().send(sender, b.pinned() ? "backup-list-line-pinned" : "backup-list-line",
                            unparsed("time", Texts.at(plugin, Instant.ofEpochMilli(b.time()))),
                            unparsed("job", b.jobName()), unparsed("size", BackupManager.size(b.size())),
                            unparsed("targets", String.join(", ", where)), unparsed("id", b.id()));
                }
            }
            default -> {
                if (!check(sender, Perms.BACKUP_VIEW)) {
                    return;
                }
                status(sender, backups);
            }
        }
    }

    private void status(CommandSender sender, BackupManager backups) {
        if (backups.configError() != null) {
            messages().send(sender, "backup-config-broken", unparsed("error", backups.configError()));
            return;
        }
        messages().send(sender, backups.enabled() ? "backup-status-on" : "backup-status-off");
        BackupManager.Progress p = backups.progress();
        if (p != null) {
            int percent = p.total() <= 0 ? 0 : (int) Math.min(100, p.done() * 100 / p.total());
            messages().send(sender, "backup-status-running", unparsed("job", p.jobName()),
                    unparsed("percent", String.valueOf(percent)));
        }
        for (BackupConfig.Job job : backups.config().jobs().values()) {
            BackupManager.LastRun last = backups.lastRun(job.id());
            long next = backups.enabled() ? backups.next(job) : 0;
            messages().send(sender, last == null ? "backup-status-job-never" : last.ok() ? "backup-status-job" : "backup-status-job-failed",
                    unparsed("job", job.name()), unparsed("id", job.id()),
                    unparsed("last", last == null ? "-" : Texts.at(plugin, Instant.ofEpochMilli(last.time()))),
                    unparsed("next", next == 0 ? "-" : Texts.at(plugin, Instant.ofEpochMilli(next))),
                    unparsed("error", last == null ? "" : last.error()));
        }
    }

    private boolean check(CommandSender sender, String permission) {
        if (sender.hasPermission(permission)) {
            return true;
        }
        messages().send(sender, "no-permission");
        return false;
    }

    static List<String> complete(MRAdmin plugin, CommandSender sender, String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 2) {
            if (sender.hasPermission(Perms.BACKUP_VIEW)) {
                options.addAll(List.of("status", "list"));
            }
            if (sender.hasPermission(Perms.BACKUP_RUN)) {
                options.addAll(List.of("run", "cancel"));
            }
        } else if (args.length == 3 && args[1].equalsIgnoreCase("run") && sender.hasPermission(Perms.BACKUP_RUN)) {
            options.addAll(plugin.backups().config().jobs().keySet());
        }
        return options;
    }
}

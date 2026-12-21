package cn.qszzhiyuan.qiying_npc;

import java.time.ZonedDateTime;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** All clocks are sampled by the server. Wait starts persist, a stay requires the same session. */
final class QuestTimers {
    record Now(long millis,long date,long ticks,long day,UUID session,String dimension) {
        static Now sample(long ticks,long dayTime,UUID session,String dimension) {
            var local=ZonedDateTime.now();
            return new Now(local.toInstant().toEpochMilli(),local.toLocalDate().toEpochDay(),ticks,
                Math.floorDiv(dayTime,24000L),session,dimension);
        }
        long clock(NpcConfig.Goal g) {
            if(g.days()) return g.realTime?date:day;
            return g.realTime?millis:ticks;
        }
    }
    // Store the start once for this attempt. Changing units or reconnecting never restarts it.
    static void beginLimit(CompoundTag data,long now) {
        if(!data.contains("LimitStart")) data.putLong("LimitStart",now);
    }
    static long remaining(CompoundTag data,NpcConfig.Goal limit,long now) {
        if(!data.contains("LimitStart")) return 0;
        long elapsed=Math.max(0L,now-data.getLong("LimitStart"));
        return Math.max(0L,limit.duration()-elapsed/1000L);
    }
    static int elapsed(CompoundTag progress,NpcConfig.Goal goal) {
        return progress.getCompound("Timers").getCompound(goal.key()).getInt("Elapsed");
    }
    static void sample(CompoundTag progress,NpcConfig.Goal goal,Now now,boolean inside) {
        String key=goal.key();
        if(progress.getInt(key)>=1) return;
        var timers=progress.getCompound("Timers");
        if(goal.stay() && !inside) {timers.remove(key);return;}
        if(!progress.contains("Timers")) progress.put("Timers",timers);
        var timer=timers.getCompound(key);
        if(!timers.contains(key)) timers.put(key,timer);
        long elapsed;
        if(goal.stay()) {
            long gap=now.ticks-timer.getLong("Last");
            if(!timer.hasUUID("Session") || !now.session.equals(timer.getUUID("Session"))
                || !now.dimension.equals(timer.getString("Dimension")) || gap<0 || gap>1) {
                timer.putUUID("Session",now.session);
                timer.putString("Dimension",now.dimension);
                timer.putLong("Start",now.ticks);
            }
            timer.putLong("Last",now.ticks);
            elapsed=(now.ticks-timer.getLong("Start"))/20;
        } else {
            long clock=now.clock(goal);
            if(!timer.contains("Start")) timer.putLong("Start",clock);
            long delta=Math.max(0,clock-timer.getLong("Start"));
            elapsed=goal.days()?delta+1:delta/(goal.realTime?1000:20);
        }
        if(elapsed>=goal.duration()) {
            progress.putInt(key,1);
            timers.remove(key);
        } else timer.putInt("Elapsed",(int)elapsed);
    }
}

package org.ax1.sentinel;

import static org.ax1.sentinel.Model.*;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import org.ax1.sentinel.World.Entity;

/** Platform-independent rules. Audio is deliberately not part of the random stream. */
public final class Game implements Serializable {
    private static final long serialVersionUID = 1;
    public static final double TICK_HZ = 1193182.0 / 21845, TAU = Math.PI * 2;
    public static final int NONE = 0, PARTIAL = 64, FULL = 128;
    public final World world;
    public final int number;
    public int playerId, energy = 10, ticks, revision, nextNumber, lossModel;
    public String status = "preview", lossReason = "";
    public double warning, enemyClockPhase = 255.0 / 256;
    private final List<Event> events = new ArrayList<>();
    public static final class Event implements Serializable {
        private static final long serialVersionUID = 1;
        public final String type, message;
        public final int number;
        Event(String type, String message, int number) {
            this.type = type;
            this.message = message;
            this.number = number;
        }
    }
    public static final class Point {
        public final double x, y, elevation;
        public Point(double x, double y, double elevation) {
            this.x = x;
            this.y = y;
            this.elevation = elevation;
        }
    }
    public static final class Contact {
        public int x, y, supportId = -1;
        public String kind = "ground";
        public boolean downward;
        public Point point;
    }
    private static final class Target {
        Entity object;
        int visibility;
        boolean immediate;
        Target(Entity e, int v, boolean immediate) {
            object = e;
            visibility = v;
            this.immediate = immediate;
        }
    }
    public Game(int number) {
        world = new World(number);
        this.number = number;
        playerId = world.playerId;
    }
    public Entity player() {
        return world.get(playerId);
    }
    public void start() {
        if (status.equals("preview"))
            status = "playing";
    }
    private void emit(String type) {
        events.add(new Event(type, "", 0));
    }
    private void message(String message) {
        events.add(new Event("message", message, 0));
    }
    public List<Event> takeEvents() {
        List<Event> out = new ArrayList<>(events);
        events.clear();
        return out;
    }
    public void changeEnergy(int amount) {
        energy = (energy + amount) & 63;
        emit("energy");
    }
    private boolean fail(String message) {
        events.add(new Event("error", message, 0));
        return false;
    }
    private void changed(String type) {
        revision++;
        emit(type);
    }
    private static double angleDifference(double a, double b) {
        return Math.atan2(Math.sin(a - b), Math.cos(a - b));
    }
    public boolean clearLine(Point from, Point to, int... ignored) {
        double dx = to.x - from.x, dy = to.y - from.y, de = to.elevation - from.elevation;
        int steps = Math.max(2, (int) Math.ceil(Math.hypot(dx, dy) * 32));
        for (int i = 1; i < steps; i++) {
            double t = (double) i / steps, x = from.x + dx * t, y = from.y + dy * t,
                   elevation = from.elevation + de * t;
            if (world.surface(x, y) > elevation + .015)
                return false;
            for (Entity e = world.head((int) Math.floor(x), (int) Math.floor(y)); e != null;
                e = world.get(e.support)) {
                boolean skip = false;
                for (int id : ignored)
                    if (id == e.id)
                        skip = true;
                if (skip)
                    continue;
                if (Math.abs(x - e.x - .5) > .28 || Math.abs(y - e.y - .5) > .28)
                    continue;
                if (e.elevation + SIGHT_TOP[e.model] > elevation && base(e) < elevation)
                    return false;
            }
        }
        return true;
    }
    public int sight(Entity observer, Entity target) {
        return sight(observer, target, 5.0 / 64);
    }
    public int sight(Entity observer, Entity target, double coneTurns) {
        if (observer == null || target == null || observer.id == target.id)
            return NONE;
        double bearing = Math.atan2(target.x - observer.x, target.y - observer.y);
        if (Math.abs(angleDifference(bearing, observer.headingTurns * TAU)) > coneTurns / 2 * TAU)
            return NONE;
        Point from = new Point(observer.x + .5, observer.y + .5, observer.elevation);
        boolean high = clearLine(from, new Point(target.x + .5, target.y + .5, target.elevation), observer.id,
            target.id, target.support);
        boolean low = clearLine(from, new Point(target.x + .5, target.y + .5, base(target)), observer.id,
            target.id, target.support);
        return low ? FULL : high ? PARTIAL : NONE;
    }
    public Entity supportAt(int x, int y) {
        for (Entity e = world.head(x, y); e != null; e = world.get(e.support))
            if (support(e.model))
                return e;
        return null;
    }
    public boolean canUseContact(Contact c) {
        Entity player = player();
        if (c == null || player == null || !world.inside(c.x, c.y) || !world.flat(c.x, c.y)
            || (c.x == player.x && c.y == player.y))
            return false;
        Point p = c.point;
        if (p == null || !Double.isFinite(p.x) || !Double.isFinite(p.y) || !Double.isFinite(p.elevation)
            || p.x < c.x || p.x > c.x + 1 || p.y < c.y || p.y > c.y + 1)
            return false;
        Entity s = supportAt(c.x, c.y);
        String kind = s == null ? "ground" : s.model == BOULDER ? "boulder" : "pedestal";
        if (!kind.equals(c.kind) || c.supportId != (s == null ? -1 : s.id))
            return false;
        if (s == null)
            return c.downward && Math.abs(p.elevation - world.height(c.x, c.y)) < .00001;
        if (s.model == BOULDER)
            return Math.hypot(p.x - c.x - .5, p.y - c.y - .5) <= 7.0 / 16 + .015
                && p.elevation >= base(s) - .015 && p.elevation <= top(s) + .015;
        double top = top(s);
        return c.downward && Math.max(Math.abs(p.x - c.x - .5), Math.abs(p.y - c.y - .5)) < 100.0 / 256
            && p.elevation >= top - 1.0 / 16 && p.elevation <= top + .00001;
    }
    public boolean action(String action, Contact contact) {
        if (!status.equals("playing"))
            return false;
        if (action.equals("hyperspace"))
            return hyperspace(null);
        if (contact == null || !world.inside(contact.x, contact.y))
            return fail("AIM AT A SUPPORTING SURFACE");
        Entity head = world.head(contact.x, contact.y);
        if (head != null && head.id == playerId)
            return fail("THIS IS YOUR ROBOT");
        if (!canUseContact(contact))
            return fail("AIM AT THE SQUARE OR ITS TOP SUPPORT");
        if (action.equals("transfer"))
            return transfer(head);
        if (action.equals("absorb"))
            return absorb(head);
        int model = action.equals("tree") ? TREE
            : action.equals("boulder")    ? BOULDER
            : action.equals("robot")      ? ROBOT
                                          : -1;
        if (model < 0)
            return fail("UNKNOWN ACTION");
        if (head != null && !support(head.model))
            return fail("THAT SQUARE IS OCCUPIED");
        if (energy < ENERGY[model])
            return fail("NOT ENOUGH ENERGY");
        Entity e = world.allocate(model);
        if (e == null)
            return fail("NO FREE OBJECT SLOTS");
        if (!world.attach(e, contact.x, contact.y)) {
            world.objects[e.id] = null;
            return fail("CANNOT CREATE HERE");
        }
        if (model == ROBOT)
            e.headingTurns = wrap(player().headingTurns + .5);
        changeEnergy(-ENERGY[model]);
        changed("create");
        return true;
    }
    private boolean transfer(Entity robot) {
        if (robot == null || robot.model != ROBOT)
            return fail("AIM AT ANOTHER ROBOT");
        playerId = robot.id;
        changed("transfer");
        if (world.objects[0] == null && robot.x == world.sentinelX && robot.y == world.sentinelY)
            message("HYPERSPACE TO THE NEXT LANDSCAPE");
        return true;
    }
    private boolean absorb(Entity e) {
        if (e == null || e.model == PEDESTAL)
            return fail("NOTHING HERE CAN BE ABSORBED");
        if (world.objects[0] == null)
            return fail(player().x == world.sentinelX && player().y == world.sentinelY
                    ? "HYPERSPACE TO THE NEXT LANDSCAPE"
                    : "THE SENTINEL IS GONE - REACH ITS PEDESTAL");
        int value = ENERGY[e.model];
        if (!remove(e))
            return fail("REMOVE THE TOP OBJECT FIRST");
        changeEnergy(value);
        changed("absorb");
        if (e.model == SENTINEL)
            message("CREATE A ROBOT ON THE PEDESTAL, TRANSFER, THEN HYPERSPACE");
        return true;
    }
    public boolean hyperspace(Entity cause) {
        Entity previous = player(), robot = world.allocate(ROBOT);
        if (robot == null)
            return fail("NO FREE ROBOT SLOT");
        if (!world.placeFlat(robot, (int) Math.floor(previous.elevation) + 1)) {
            world.objects[robot.id] = null;
            return fail("NO HYPERSPACE DESTINATION");
        }
        if (energy < 3) {
            world.detach(robot);
            lose("HYPERSPACE NEEDS THREE ENERGY", cause);
            return false;
        }
        changeEnergy(-3);
        playerId = robot.id;
        changed("hyperspace");
        if (previous.x == world.sentinelX && previous.y == world.sentinelY && world.objects[0] == null) {
            status = "won";
            nextNumber = (number + energy) % 10000;
            events.add(new Event("win", "", nextNumber));
        }
        return true;
    }
    public void lose(String reason, Entity attacker) {
        status = "lost";
        warning = 1;
        lossModel = attacker == null ? ROBOT : attacker.model;
        lossReason = reason;
        emit("loss");
    }
    private boolean remove(Entity e) {
        if (!world.detach(e))
            return false;
        for (Entity owner : world.objects)
            if (owner != null && owner.meanie == e.id)
                owner.meanie = -1;
        return true;
    }
    public void absorbUnit(Entity owner, Entity victim) {
        if (victim.id == playerId) {
            if (energy == 0)
                lose("YOUR ROBOT HAS BEEN ABSORBED", owner);
            else {
                changeEnergy(-1);
                emit("drain");
            }
        } else if (victim.model == TREE || victim.model == MEANIE) {
            remove(victim);
            changed("enemyAbsorb");
        } else {
            victim.model = victim.model == ROBOT ? BOULDER : TREE;
            changed("enemyAbsorb");
        }
        owner.replant++;
        owner.scanDelay = 30;
    }
    public boolean makeMeanie(Entity owner, Entity target) {
        for (int id = 63; id >= 0; id--) {
            Entity t = world.objects[id];
            if (t == null || t.model != TREE || Math.abs(t.x - target.x) >= 10
                || Math.abs(t.y - target.y) >= 10)
                continue;
            if (sight(target, t, 5.0 / 32) == NONE)
                continue;
            t.model = MEANIE;
            t.meanieTarget = target.id;
            owner.meanie = t.id;
            owner.target = target.id;
            owner.scanDelay = 50;
            owner.absorbDelay = 1;
            owner.sight = PARTIAL;
            changed("meanie");
            return true;
        }
        return false;
    }
    private Target chooseTarget(Entity owner) {
        Entity partial = null;
        for (int id = 63; id >= 0; id--) {
            Entity e = world.objects[id];
            if (e == null || e.model != ROBOT)
                continue;
            int sight = sight(owner, e);
            if (sight == FULL && world.head(e.x, e.y) == e)
                return new Target(e, sight, false);
            if (e.id == playerId && sight != NONE)
                partial = e;
        }
        if (partial != null)
            return new Target(partial, PARTIAL, false);
        for (int id = 63; id >= 0; id--) {
            Entity e = world.objects[id];
            if (e == null || (e.model != TREE && e.model != BOULDER) || (e.support < 0 && e.model != BOULDER)
                || world.head(e.x, e.y) != e)
                continue;
            int sight = sight(owner, e);
            if (sight == FULL)
                return new Target(e, sight, true);
        }
        return new Target(null, NONE, false);
    }
    private void updateMeanie(Entity owner, Entity meanie) {
        Entity target = world.get(meanie.meanieTarget);
        double difference = target == null
            ? 0
            : angleDifference(
                  Math.atan2(target.x - meanie.x, target.y - meanie.y), meanie.headingTurns * TAU);
        if (target != null && Math.abs(difference) > 5.0 / 128 * TAU) {
            meanie.headingTurns = wrap(meanie.headingTurns + Math.signum(difference) / 32);
            owner.scanDelay = 10;
            emit("meanieTurn");
        } else if (target == null || target.id != playerId || sight(meanie, target) == NONE) {
            meanie.model = TREE;
            owner.meanie = -1;
            owner.absorbDelay = 0;
            changed("meanieEnd");
        } else {
            emit("forcedHyperspace");
            hyperspace(meanie);
        }
    }
    private void updateSentry(Entity owner) {
        Entity victim = owner.absorbDelay != 0 ? world.get(owner.target) : null;
        int visibility = victim == null ? NONE : sight(owner, victim);
        boolean immediate = false;
        if (visibility == NONE) {
            owner.absorbDelay = 0;
            Target t = chooseTarget(owner);
            victim = t.object;
            visibility = t.visibility;
            immediate = t.immediate;
        }
        if (victim != null && visibility != NONE) {
            owner.target = victim.id;
            owner.sight = visibility;
            if (immediate) {
                absorbUnit(owner, victim);
                owner.absorbDelay = 0;
            } else if (owner.absorbDelay == 0)
                owner.absorbDelay = 120;
            else if (owner.absorbDelay == 1) {
                if (visibility == FULL) {
                    absorbUnit(owner, victim);
                    owner.absorbDelay = victim.id == playerId ? 1 : 0;
                } else if (!makeMeanie(owner, victim))
                    owner.absorbDelay = 0;
            }
            if (victim.id == playerId)
                warning = Math.max(warning, visibility == FULL ? 1 : .5);
        } else {
            owner.target = -1;
            owner.sight = NONE;
            if (owner.turnDelay <= 1) {
                owner.headingTurns = wrap(owner.headingTurns + owner.turnStepTurns);
                owner.turnDelay = 200;
                emit("sentryTurn");
            }
        }
    }
    public void tick() {
        if (!status.equals("playing"))
            return;
        ticks++;
        enemyClockPhase += 95.0 / 256;
        if (enemyClockPhase >= 1) {
            enemyClockPhase--;
            for (Entity e : world.objects)
                if (e != null && enemy(e.model)) {
                    if (e.scanDelay >= 2)
                        e.scanDelay--;
                    if (e.turnDelay >= 2)
                        e.turnDelay--;
                    if (e.absorbDelay >= 2)
                        e.absorbDelay--;
                }
        }
        warning = 0;
        for (int slot = 0; slot < 8; slot++) {
            Entity owner = world.objects[slot];
            if (owner == null || !enemy(owner.model))
                continue;
            if (owner.replant != 0) {
                Entity tree = world.allocate(TREE);
                if (tree != null) {
                    if (world.placeFlat(tree, world.heightLimit)) {
                        owner.replant--;
                        changed("replant");
                        continue;
                    }
                    world.objects[tree.id] = null;
                }
            }
            Entity meanie = world.get(owner.meanie);
            if (owner.scanDelay > 1)
                continue;
            if (meanie != null)
                updateMeanie(owner, meanie);
            else
                updateSentry(owner);
            if (!status.equals("playing"))
                break;
        }
        if (status.equals("playing")) {
            warning = 0;
            for (int i = 0; i < 8; i++) {
                Entity e = world.objects[i];
                if (e != null && enemy(e.model) && e.target == playerId && e.absorbDelay != 0)
                    warning = Math.max(warning, e.sight == FULL ? 1 : .5);
            }
        }
    }
}

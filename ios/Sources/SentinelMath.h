#ifndef SENTINEL_MATH_H
#define SENTINEL_MATH_H
#include <math.h>
#include <stdbool.h>

typedef struct {
    double x, y, z;
} SMVector;

typedef struct {
    double x, y, z, w;
} SMQuaternion;

static const double SMTau = 6.28318530717958647692;

static inline SMQuaternion SMIdentity(void) {
    return (SMQuaternion){0, 0, 0, 1};
}

static inline SMQuaternion SMMultiply(SMQuaternion a, SMQuaternion b) {
    return (SMQuaternion){
        a.w * b.x + a.x * b.w + a.y * b.z - a.z * b.y, a.w * b.y - a.x * b.z + a.y * b.w + a.z * b.x,
        a.w * b.z + a.x * b.y - a.y * b.x + a.z * b.w, a.w * b.w - a.x * b.x - a.y * b.y - a.z * b.z};
}

static inline SMQuaternion SMInverse(SMQuaternion q) {
    return (SMQuaternion){-q.x, -q.y, -q.z, q.w};
}

static inline SMQuaternion SMNormalize(SMQuaternion q) {
    double n = sqrt(q.x * q.x + q.y * q.y + q.z * q.z + q.w * q.w);
    return n > 0 ? (SMQuaternion){q.x / n, q.y / n, q.z / n, q.w / n} : SMIdentity();
}

static inline SMQuaternion SMAxis(double x, double y, double z, double angle) {
    double s = sin(angle / 2);
    return (SMQuaternion){x * s, y * s, z * s, cos(angle / 2)};
}

static inline SMVector SMRotate(SMQuaternion q, SMVector p) {
    SMQuaternion v = SMMultiply(SMMultiply(q, (SMQuaternion){p.x, p.y, p.z, 0}), SMInverse(q));
    return (SMVector){v.x, v.y, v.z};
}

static inline SMQuaternion SMView(double heading, double pitch, double roll) {
    return SMMultiply(SMMultiply(SMAxis(0, 1, 0, -heading * SMTau), SMAxis(1, 0, 0, pitch)),
                      SMAxis(0, 0, 1, roll));
}

static inline double SMBearing(SMQuaternion q) {
    SMVector f = SMRotate(q, (SMVector){0, 0, -1});
    if (hypot(f.x, f.z) > 1e-6)
        return atan2(f.x, -f.z);
    SMVector r = SMRotate(q, (SMVector){1, 0, 0});
    return atan2(r.z, r.x);
}

static inline double SMHeading(SMQuaternion q, double previous) {
    SMVector f = SMRotate(q, (SMVector){0, 0, -1});
    if (hypot(f.x, f.z) < 1e-6)
        return previous;
    double n = floor(atan2(f.x, -f.z) / SMTau * 256 + .5) / 256;
    return n - floor(n);
}

typedef struct {
    SMQuaternion world, offset, anchor;
    double steadySeconds;
    bool anchored;
} SMCalibration;

static inline SMQuaternion SMSensorBasis(void) {
    return SMAxis(1, 0, 0, -SMTau / 4);
}

static inline void SMAlign(SMCalibration *c, SMQuaternion sensor, SMQuaternion camera) {
    SMQuaternion basis = SMSensorBasis();
    double yaw = SMBearing(SMMultiply(basis, sensor)) - SMBearing(camera);
    c->world = SMMultiply(SMAxis(0, 1, 0, yaw), basis);
    c->offset = SMNormalize(SMMultiply(SMInverse(SMMultiply(c->world, sensor)), camera));
}

static inline SMQuaternion SMCamera(SMCalibration *c, SMQuaternion sensor) {
    return SMNormalize(SMMultiply(SMMultiply(c->world, sensor), c->offset));
}

static inline void SMResetSteady(SMCalibration *c) {
    c->anchored = false;
    c->steadySeconds = 0;
}

static inline bool SMSettled(SMCalibration *c, SMQuaternion sensor, double seconds) {
    SMQuaternion pose = SMMultiply(SMSensorBasis(), sensor);
    SMVector f = SMRotate(pose, (SMVector){0, 0, -1}), r = SMRotate(pose, (SMVector){1, 0, 0}),
             u = SMRotate(pose, (SMVector){0, 1, 0});
    double tolerance = sin(SMTau / 24);
    if (fabs(f.y) > tolerance || fabs(r.y) > tolerance || u.y < 0) {
        SMResetSteady(c);
        return false;
    }
    double dot = fabs(sensor.x * c->anchor.x + sensor.y * c->anchor.y + sensor.z * c->anchor.z +
                      sensor.w * c->anchor.w);
    if (!c->anchored || dot < cos(SMTau / 360)) {
        c->anchor = sensor;
        c->anchored = true;
        c->steadySeconds = 0;
    } else
        c->steadySeconds += seconds;
    return c->steadySeconds >= .5;
}
#endif

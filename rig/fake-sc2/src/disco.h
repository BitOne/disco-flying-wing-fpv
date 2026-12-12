/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 *
 * fake-sc2: the Disco's own settings and states, beyond the flight itself.
 *
 * Modelled on the Disco firmware 1.7.1 (disco_update.plf): the commands its
 * flight program (dragon-prog) decodes and the events it generates, with the
 * defaults of its etc/default-dragon.conf. See NOTES.md, "Disco firmware vs
 * the fake".
 */
#ifndef FAKE_DISCO_H
#define FAKE_DISCO_H

#include <stdint.h>
#include <libpomp.h>
#include "arsdk/arsdk.h"
#include "rc.h"

#define DISCO_MISSION_MAX 200

/* Settings: kept across connections, like the drone's config file. */
struct disco_settings {
	char     name[33];          /* product name, also the Wi-Fi SSID */
	char     country[3];
	uint8_t  auto_country;
	uint8_t  outdoor;
	/* geofence and piloting */
	float    max_altitude, min_altitude, max_distance;
	uint8_t  no_fly_over_max_distance;
	int32_t  circling_direction;   /* 0 CW, 1 CCW */
	uint16_t circling_altitude;    /* m */
	int32_t  pitch_mode;           /* 0 normal, 1 inverted */
	/* return home */
	int32_t  home_type;            /* 0 take-off, 1 pilot */
	uint16_t return_home_delay;    /* s */
	uint8_t  rth_on_disconnect;    /* flight plan: return home on disconnect */
	/* camera */
	int32_t  picture_format, white_balance;
	float    exposure, saturation;
	uint8_t  timelapse;
	float    timelapse_interval;
	uint8_t  video_autorecord;
	int32_t  video_stabilization, video_recording_mode;
	int32_t  video_framerate, video_resolutions;
	float    camera_tilt, camera_pan;  /* digital camera orientation, deg */
	/* Wi-Fi */
	int32_t  wifi_type, wifi_band;
	uint8_t  wifi_channel;
	int32_t  wifi_security;
	char     wifi_key[65];
};

struct disco {
	struct pomp_loop      *loop;
	struct arsdk_cmd_itf  *itf;     /* NULL when no app is connected */
	struct disco_settings s;

	/* Wi-Fi: the factory country (the firmware's /factory/country_setting.txt;
	 * CA, IL, US lock the automatic choice), and a restart to apply a change */
	char       factory_country[3];
	char       serial[33];
	char       software[16];        /* firmware version, "1.7.1" */

	/* the Disco's files (shared with rig/disco-ftp): media written there,
	 * flight plans read from there; empty: none */
	char       fs[256];
	char       samples[256];        /* sample.mp4, sample.jpg, thumb.jpg */
	int        wifi_restart;        /* set when a change needs the Wi-Fi restarted */

	/* media */
	int        recording;           /* video recording in progress */
	uint64_t   recording_start_ms;
	uint16_t   photos, videos;
	int        picture_busy;
	struct pomp_timer *picture_timer;

	/* flight meter, counted by disco_flying_state() */
	uint16_t   flights;
	uint16_t   last_flight_s;
	uint32_t   total_flight_s;
	uint64_t   takeoff_ms;          /* 0 when on the ground */
	char       run_id[33];

	/* calibrations */
	int        magneto_step;        /* 0 idle, 1..3 axis being calibrated */
	int        pitot_calibrating;
	struct pomp_timer *calib_timer;

	/* alerts */
	int32_t    alert;               /* ARSDK_ARDRONE3_PILOTINGSTATE_ALERTSTATECHANGED_STATE_* */
	int        alert_forced;        /* set from the control socket */

	/* pilot position (controller GPS), for the pilot home type */
	double     pilot_lat, pilot_lon;  /* 500 = unknown */

	/* flight plan (Mavlink feature): the playing state, and the plan read
	 * from the file the app uploaded (rig/disco-ftp, <fs>/flightplan) */
	struct {
		int    cmd;     /* MAV_CMD: 16 waypoint, 20 RTL, 21 land, 22 take-off,
		                 * 93 delay, 178 speed, 2000/2001 photos, 2500/2501 video */
		double p1, p2;
		double lat, lon, alt;
	} mission[DISCO_MISSION_MAX];
	int        mission_count;
	int        fp_resume;           /* the last start resumed a paused plan */
	int32_t    mavlink_state;       /* ARSDK_COMMON_MAVLINKSTATE_MAVLINKFILEPLAYINGSTATECHANGED_STATE_* */
	char       mavlink_file[128];
	int        fp_request;          /* DISCO_FP_*: for the fake's flight, reset by it */

	uint8_t    is_piloting;
	uint8_t    gps_fixed;

	/* camera orientation moving at a velocity (the controller's slider,
	 * Camera.Velocity), deg/s */
	float      cam_vel_tilt, cam_vel_pan;
	struct pomp_timer *cam_timer;

	/* injected failures (disco_fail), DISCO_FAIL_* bits */
	uint32_t   failures;

	/* the RC receiver for a hobby radio (rc.h) */
	struct disco_rc rc;
};

/* Failures of the Disco itself (the control socket's "fail"). */
enum {
	DISCO_FAIL_MOTOR        = 1 << 0,  /* motor error (stalled) */
	DISCO_FAIL_MAGNETO      = 1 << 1,  /* magnetometer needs calibrating */
	DISCO_FAIL_PITOT        = 1 << 2,  /* pitot needs calibrating */
	DISCO_FAIL_OVERHEAT     = 1 << 3,
	DISCO_FAIL_CAMERA       = 1 << 4,  /* camera KO: no picture, video */
	DISCO_FAIL_STORAGE      = 1 << 5,  /* internal memory full */
	DISCO_FAIL_IMU          = 1 << 6,  /* sensors reported KO */
	DISCO_FAIL_BAROMETER    = 1 << 7,
	DISCO_FAIL_ULTRASOUND   = 1 << 8,
	DISCO_FAIL_VERTICAL_CAMERA = 1 << 9,
	DISCO_FAIL_LINK_WEAK    = 1 << 10, /* weak Wi-Fi signal */
};

enum { DISCO_FP_NONE, DISCO_FP_START, DISCO_FP_PAUSE, DISCO_FP_STOP };

void disco_init(struct disco *d, struct pomp_loop *loop, const char *name);
/**
 * Sets the serial number the Disco reports (ProductSerialHigh, its first
 * 6 characters, and ProductSerialLow, the rest), as in its beacon.
 */
void disco_set_serial(struct disco *d, const char *serial);
/* where the Disco's files go (rig/disco-ftp's root) and the sample media */
void disco_set_fs(struct disco *d, const char *fs, const char *samples);
/* a firmware update uploaded (<fs>/update/disco_update.plf): its version
 * in out (from the PLF header), the file consumed; 0 none, -1 invalid */
int disco_take_update(struct disco *d, char *version, size_t len);
/* empties the Disco's media and thumbnails (tests) */
void disco_media_clear(struct disco *d);
/* a flight plan item done (Mavlink MissionItemExecuted) */
void disco_mission_executed(struct disco *d, int index);
void disco_clear(struct disco *d);
void disco_reset_settings(struct disco_settings *s, const char *name);

/* Connection: the drone's answers to AllSettings and AllStates, sent
 * before AllSettingsChanged / AllStatesChanged. */
void disco_send_settings(struct disco *d);
void disco_send_states(struct disco *d);

/* A command from the app; returns 1 if it is one of the Disco's own. */
int disco_recv_cmd(struct disco *d, const struct arsdk_cmd *cmd);

/* Events from the flight: flying state changes (auto record, flight meter),
 * battery level (alerts), GPS fix (home type availability). */
void disco_flying_state(struct disco *d, int32_t state);
void disco_battery(struct disco *d, uint8_t battery);
void disco_gps_fix(struct disco *d, uint8_t fixed);

/* The controller's mapped buttons and slider (sc2.c). */
void disco_video_toggle(struct disco *d);
void disco_take_picture(struct disco *d);
/* starts or stops the video (a flight plan's camera steps) */
void disco_video_record(struct disco *d, int start);
void disco_exposure_step(struct disco *d, int step);
void disco_center_camera(struct disco *d);
void disco_camera_velocity(struct disco *d, float tilt, float pan);

/* Injects or clears a failure by name (motor, magneto, pitot, overheat,
 * camera, storage, imu, barometer, ultrasound, vertical_camera, link_weak);
 * -EINVAL for an unknown name. */
int disco_fail(struct disco *d, const char *name, int on);
const char *disco_fail_names(void);

/* The flight plan ended (landed, or stopped by another command). */
void disco_flight_plan_stopped(struct disco *d);

/* Control socket helpers. */
int disco_set_alert(struct disco *d, const char *name);
int disco_status(const struct disco *d, char *buf, size_t len);

#endif /* FAKE_DISCO_H */

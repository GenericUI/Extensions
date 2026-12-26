#ifndef GENERICUI_VLC_PLUGIN_ABI_3_0_0F_H
#define GENERICUI_VLC_PLUGIN_ABI_3_0_0F_H

#include <dlfcn.h>
#include <mach-o/dyld.h>
#include <stddef.h>
#include <stdint.h>
#include <string.h>

/*
 * Self-contained LP64 (arm64 / x86_64) subset of the VLC 3.0.0f plugin ABI
 * verified against /Applications/VLC.app/Contents/MacOS/plugins/libopus_plugin.dylib
 * and libvlccore.9.dylib. Zero link-time dependency on libvlccore.dylib.
 */

#define VLC_SUCCESS 0
#define VLC_EGENERIC (-1)
#define VLC_ENOMEM (-2)
#define VLCDEC_SUCCESS 0
#define VLC_TS_INVALID 0
#define CLOCK_FREQ 1000000LL

#define AUDIO_ES 2

/* FourCCs (little-endian) */
#define VLC_CODEC_OPUS 0x7375704fU /* 'Opus' */
#define VLC_CODEC_FL32 0x6c323366U /* 'f32l' */

/* Block flags */
#define BLOCK_FLAG_DISCONTINUITY 0x0001U
#define BLOCK_FLAG_CORRUPTED     0x0400U

/* Log levels */
#define VLC_MSG_INFO 0
#define VLC_MSG_ERR  1
#define VLC_MSG_WARN 2
#define VLC_MSG_DBG  3

/* Module descriptor opcodes for vlc_set_cb */
#define VLC_MODULE_CREATE      0x0
#define VLC_MODULE_CAPABILITY  0x102
#define VLC_MODULE_SCORE       0x103
#define VLC_MODULE_CB_OPEN     0x104
#define VLC_MODULE_CB_CLOSE    0x105
#define VLC_MODULE_NAME        0x107
#define VLC_MODULE_SHORTNAME   0x108
#define VLC_MODULE_DESCRIPTION 0x109

/* Audio output channel masks */
#define AOUT_CHAN_CENTER       0x0001U
#define AOUT_CHAN_LEFT         0x0002U
#define AOUT_CHAN_RIGHT        0x0004U
#define AOUT_CHAN_REARCENTER   0x0010U
#define AOUT_CHAN_REARLEFT     0x0020U
#define AOUT_CHAN_REARRIGHT    0x0040U
#define AOUT_CHAN_MIDDLELEFT   0x0100U
#define AOUT_CHAN_MIDDLERIGHT  0x0200U
#define AOUT_CHAN_LFE          0x1000U
#define AOUT_CHAN_MAX          9

typedef int64_t vlc_mtime_t;

typedef int (*vlc_set_cb)(void *opaque, void *target, int propid, ...);

typedef struct vlc_date_t {
    vlc_mtime_t date;
    uint32_t i_divider_num;
    uint32_t i_divider_den;
    uint32_t i_remainder;
    uint32_t _pad;
} vlc_date_t;

_Static_assert(sizeof(vlc_date_t) == 24, "vlc_date_t must be 24 bytes on LP64");

typedef struct vlc_block_t {
    struct vlc_block_t *p_next;      /* +0x00 */
    uint8_t *p_buffer;               /* +0x08 */
    size_t i_buffer;                 /* +0x10 */
    uint8_t *p_start;                /* +0x18 */
    size_t i_size;                   /* +0x20 */
    uint32_t i_flags;                /* +0x28 */
    unsigned i_nb_samples;           /* +0x2c */
    vlc_mtime_t i_pts;               /* +0x30 */
    vlc_mtime_t i_dts;               /* +0x38 */
    vlc_mtime_t i_length;            /* +0x40 */
    void (*pf_release)(struct vlc_block_t *); /* +0x48 */
} vlc_block_t;

_Static_assert(offsetof(vlc_block_t, p_buffer) == 0x08, "vlc_block_t.p_buffer");
_Static_assert(offsetof(vlc_block_t, i_buffer) == 0x10, "vlc_block_t.i_buffer");
_Static_assert(offsetof(vlc_block_t, i_flags) == 0x28, "vlc_block_t.i_flags");
_Static_assert(offsetof(vlc_block_t, i_nb_samples) == 0x2c, "vlc_block_t.i_nb_samples");
_Static_assert(offsetof(vlc_block_t, i_pts) == 0x30, "vlc_block_t.i_pts");
_Static_assert(offsetof(vlc_block_t, i_dts) == 0x38, "vlc_block_t.i_dts");
_Static_assert(offsetof(vlc_block_t, i_length) == 0x40, "vlc_block_t.i_length");
_Static_assert(offsetof(vlc_block_t, pf_release) == 0x48, "vlc_block_t.pf_release");

typedef struct vlc_decoder_t {
    uint8_t _pad_00[0x30];
    void *p_sys;                                                     /* +0x30 */
    int32_t fmt_in_cat;                                              /* +0x38 */
    uint32_t fmt_in_codec;                                           /* +0x3c */
    uint8_t _pad_40[0x74 - 0x40];
    uint32_t fmt_in_audio_rate;                                      /* +0x74 */
    uint8_t _pad_78[0x90 - 0x78];
    uint8_t fmt_in_audio_channels;                                   /* +0x90 */
    uint8_t _pad_91[0x130 - 0x91];
    int32_t fmt_in_i_extra;                                          /* +0x130 */
    uint8_t _pad_134[0x138 - 0x134];
    void *fmt_in_p_extra;                                            /* +0x138 */
    uint8_t _pad_140[0x144 - 0x140];
    uint32_t fmt_out_codec;                                          /* +0x144 */
    uint8_t _pad_148[0x17c - 0x148];
    uint32_t fmt_out_audio_rate;                                     /* +0x17c */
    uint16_t fmt_out_audio_physical_channels;                        /* +0x180 */
    uint8_t _pad_182[0x184 - 0x182];
    uint32_t fmt_out_audio_channel_type;                             /* +0x184 */
    uint8_t _pad_188[0x198 - 0x188];
    uint8_t fmt_out_audio_channels;                                  /* +0x198 */
    uint8_t _pad_199[0x250 - 0x199];
    int (*pf_decode)(struct vlc_decoder_t *, vlc_block_t *);         /* +0x250 */
    vlc_block_t *(*pf_packetize)(struct vlc_decoder_t *, vlc_block_t **); /* +0x258 */
    void (*pf_flush)(struct vlc_decoder_t *);                        /* +0x260 */
    uint8_t _pad_268[0x290 - 0x268];
    int (*pf_update_format)(struct vlc_decoder_t *);                 /* +0x290 */
    uint8_t _pad_298[0x2c0 - 0x298];
    int (*pf_queue_audio)(struct vlc_decoder_t *, vlc_block_t *);    /* +0x2c0 */
} vlc_decoder_t;

_Static_assert(offsetof(vlc_decoder_t, p_sys) == 0x30, "dec.p_sys");
_Static_assert(offsetof(vlc_decoder_t, fmt_in_cat) == 0x38, "dec.fmt_in.i_cat");
_Static_assert(offsetof(vlc_decoder_t, fmt_in_codec) == 0x3c, "dec.fmt_in.i_codec");
_Static_assert(offsetof(vlc_decoder_t, fmt_in_audio_rate) == 0x74, "dec.fmt_in.audio.i_rate");
_Static_assert(offsetof(vlc_decoder_t, fmt_in_audio_channels) == 0x90, "dec.fmt_in.audio.i_channels");
_Static_assert(offsetof(vlc_decoder_t, fmt_in_i_extra) == 0x130, "dec.fmt_in.i_extra");
_Static_assert(offsetof(vlc_decoder_t, fmt_in_p_extra) == 0x138, "dec.fmt_in.p_extra");
_Static_assert(offsetof(vlc_decoder_t, fmt_out_codec) == 0x144, "dec.fmt_out.i_codec");
_Static_assert(offsetof(vlc_decoder_t, fmt_out_audio_rate) == 0x17c, "dec.fmt_out.audio.i_rate");
_Static_assert(offsetof(vlc_decoder_t, fmt_out_audio_physical_channels) == 0x180, "dec.fmt_out.audio.i_physical_channels");
_Static_assert(offsetof(vlc_decoder_t, fmt_out_audio_channel_type) == 0x184, "dec.fmt_out.audio.channel_type");
_Static_assert(offsetof(vlc_decoder_t, fmt_out_audio_channels) == 0x198, "dec.fmt_out.audio.i_channels");
_Static_assert(offsetof(vlc_decoder_t, pf_decode) == 0x250, "dec.pf_decode");
_Static_assert(offsetof(vlc_decoder_t, pf_packetize) == 0x258, "dec.pf_packetize");
_Static_assert(offsetof(vlc_decoder_t, pf_flush) == 0x260, "dec.pf_flush");
_Static_assert(offsetof(vlc_decoder_t, pf_update_format) == 0x290, "dec.pf_update_format");
_Static_assert(offsetof(vlc_decoder_t, pf_queue_audio) == 0x2c0, "dec.pf_queue_audio");

typedef struct vlc_core_api_t {
    void (*vlc_Log)(void *obj, int type, const char *module, const char *file, unsigned line, const char *func, const char *format, ...);
    void (*date_Init)(vlc_date_t *date, uint32_t num, uint32_t den);
    void (*date_Set)(vlc_date_t *date, vlc_mtime_t value);
    vlc_mtime_t (*date_Get)(const vlc_date_t *date);
    vlc_mtime_t (*date_Increment)(vlc_date_t *date, uint32_t count);
    vlc_block_t *(*decoder_NewAudioBuffer)(vlc_decoder_t *dec, int samples);
    unsigned (*aout_CheckChannelReorder)(const uint32_t *chans_in, const uint32_t *chans_out, uint32_t mask, uint8_t *table);
    void (*aout_ChannelReorder)(void *ptr, size_t bytes, uint8_t channels, const uint8_t *chans_table, uint32_t fourcc);
} vlc_core_api_t;

static inline void *vlc_core_lookup(void *handle, const char *name) {
    void *sym = dlsym(RTLD_DEFAULT, name);
    if (!sym && handle) {
        sym = dlsym(handle, name);
    }
    return sym;
}

static inline int vlc_core_resolve_api(vlc_core_api_t *api) {
    void *core_handle = NULL;
    memset(api, 0, sizeof(*api));

    api->decoder_NewAudioBuffer = (vlc_block_t *(*)(vlc_decoder_t *, int))dlsym(RTLD_DEFAULT, "decoder_NewAudioBuffer");
    if (!api->decoder_NewAudioBuffer) {
        uint32_t count = _dyld_image_count();
        for (uint32_t i = 0; i < count; i++) {
            const char *name = _dyld_get_image_name(i);
            if (name && strstr(name, "libvlccore") != NULL) {
                core_handle = dlopen(name, RTLD_LAZY | RTLD_NOLOAD);
                if (core_handle) {
                    break;
                }
            }
        }
    }

    api->vlc_Log = (void (*)(void *, int, const char *, const char *, unsigned, const char *, const char *, ...))vlc_core_lookup(core_handle, "vlc_Log");
    api->date_Init = (void (*)(vlc_date_t *, uint32_t, uint32_t))vlc_core_lookup(core_handle, "date_Init");
    api->date_Set = (void (*)(vlc_date_t *, vlc_mtime_t))vlc_core_lookup(core_handle, "date_Set");
    api->date_Get = (vlc_mtime_t (*)(const vlc_date_t *))vlc_core_lookup(core_handle, "date_Get");
    api->date_Increment = (vlc_mtime_t (*)(vlc_date_t *, uint32_t))vlc_core_lookup(core_handle, "date_Increment");
    api->decoder_NewAudioBuffer = (vlc_block_t *(*)(vlc_decoder_t *, int))vlc_core_lookup(core_handle, "decoder_NewAudioBuffer");
    api->aout_CheckChannelReorder = (unsigned (*)(const uint32_t *, const uint32_t *, uint32_t, uint8_t *))vlc_core_lookup(core_handle, "aout_CheckChannelReorder");
    api->aout_ChannelReorder = (void (*)(void *, size_t, uint8_t, const uint8_t *, uint32_t))vlc_core_lookup(core_handle, "aout_ChannelReorder");

    if (!api->date_Init || !api->date_Set || !api->date_Get || !api->date_Increment || !api->decoder_NewAudioBuffer) {
        return -1;
    }
    return 0;
}

#endif /* GENERICUI_VLC_PLUGIN_ABI_3_0_0F_H */

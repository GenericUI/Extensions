#include <AudioToolbox/AudioToolbox.h>
#include <math.h>
#include <stdlib.h>
#include <string.h>

#include "vlc_plugin_abi_3_0_0f.h"

#define OPUS_MAX_CHANNELS 8
#define OPUS_SAMPLE_RATE  48000
#define OPUS_MAX_SAMPLES  (120 * 48) /* 5760 samples = 120 ms at 48 kHz */
#define kNeedMoreData     ((OSStatus)0x6D6F7265) /* 'more' */

static const uint32_t pi_channels_maps[OPUS_MAX_CHANNELS + 1] = {
    0,
    AOUT_CHAN_CENTER,
    AOUT_CHAN_LEFT | AOUT_CHAN_RIGHT,
    AOUT_CHAN_CENTER | AOUT_CHAN_LEFT | AOUT_CHAN_RIGHT,
    AOUT_CHAN_LEFT | AOUT_CHAN_RIGHT | AOUT_CHAN_REARLEFT | AOUT_CHAN_REARRIGHT,
    AOUT_CHAN_CENTER | AOUT_CHAN_LEFT | AOUT_CHAN_RIGHT | AOUT_CHAN_REARLEFT | AOUT_CHAN_REARRIGHT,
    AOUT_CHAN_CENTER | AOUT_CHAN_LEFT | AOUT_CHAN_RIGHT | AOUT_CHAN_REARLEFT | AOUT_CHAN_REARRIGHT | AOUT_CHAN_LFE,
    AOUT_CHAN_CENTER | AOUT_CHAN_LEFT | AOUT_CHAN_RIGHT | AOUT_CHAN_MIDDLELEFT | AOUT_CHAN_MIDDLERIGHT | AOUT_CHAN_REARCENTER | AOUT_CHAN_LFE,
    AOUT_CHAN_CENTER | AOUT_CHAN_LEFT | AOUT_CHAN_RIGHT | AOUT_CHAN_MIDDLELEFT | AOUT_CHAN_MIDDLERIGHT | AOUT_CHAN_REARLEFT | AOUT_CHAN_REARRIGHT | AOUT_CHAN_LFE
};

static const uint32_t pi_3channels_in[] = {
    AOUT_CHAN_LEFT, AOUT_CHAN_CENTER, AOUT_CHAN_RIGHT, 0
};
static const uint32_t pi_4channels_in[] = {
    AOUT_CHAN_LEFT, AOUT_CHAN_RIGHT, AOUT_CHAN_REARLEFT, AOUT_CHAN_REARRIGHT, 0
};
static const uint32_t pi_5channels_in[] = {
    AOUT_CHAN_LEFT, AOUT_CHAN_CENTER, AOUT_CHAN_RIGHT, AOUT_CHAN_REARLEFT, AOUT_CHAN_REARRIGHT, 0
};
static const uint32_t pi_6channels_in[] = {
    AOUT_CHAN_LEFT, AOUT_CHAN_CENTER, AOUT_CHAN_RIGHT, AOUT_CHAN_REARLEFT, AOUT_CHAN_REARRIGHT, AOUT_CHAN_LFE, 0
};
static const uint32_t pi_7channels_in[] = {
    AOUT_CHAN_LEFT, AOUT_CHAN_CENTER, AOUT_CHAN_RIGHT, AOUT_CHAN_MIDDLELEFT, AOUT_CHAN_MIDDLERIGHT, AOUT_CHAN_REARCENTER, AOUT_CHAN_LFE, 0
};
static const uint32_t pi_8channels_in[] = {
    AOUT_CHAN_LEFT, AOUT_CHAN_CENTER, AOUT_CHAN_RIGHT, AOUT_CHAN_MIDDLELEFT, AOUT_CHAN_MIDDLERIGHT, AOUT_CHAN_REARLEFT, AOUT_CHAN_REARRIGHT, AOUT_CHAN_LFE, 0
};

static const uint32_t *const pi_opus_in_channels[OPUS_MAX_CHANNELS - 2] = {
    pi_3channels_in,
    pi_4channels_in,
    pi_5channels_in,
    pi_6channels_in,
    pi_7channels_in,
    pi_8channels_in
};

typedef struct genericui_opus_sys_t {
    vlc_core_api_t api;
    AudioConverterRef converter;
    vlc_date_t end_date;
    float *scratch_pcm;
    int channels;
    float gain_scale;
    unsigned reorder_count;
    uint8_t chan_table[AOUT_CHAN_MAX];
} genericui_opus_sys_t;

typedef struct opus_packet_ctx_t {
    const uint8_t *data;
    UInt32 size;
    UInt32 frames;
    int consumed;
    AudioStreamPacketDescription desc;
} opus_packet_ctx_t;

static int opus_packet_get_nb_samples(const uint8_t *pkt, size_t len) {
    if (!pkt || len < 1) {
        return 0;
    }
    int config = (pkt[0] >> 3) & 0x1f;
    int frame_size;
    if (config < 12) {
        static const int silk_sizes[4] = { 480, 960, 1920, 2880 };
        frame_size = silk_sizes[config & 3];
    } else if (config < 16) {
        frame_size = (config & 1) ? 960 : 480;
    } else {
        static const int celt_sizes[4] = { 120, 240, 480, 960 };
        frame_size = celt_sizes[config & 3];
    }

    int code = pkt[0] & 3;
    int nb_frames;
    if (code == 0) {
        nb_frames = 1;
    } else if (code == 1 || code == 2) {
        nb_frames = 2;
    } else {
        if (len < 2) {
            return 0;
        }
        nb_frames = pkt[1] & 0x3f;
        if (nb_frames == 0 || nb_frames > 48) {
            return 0;
        }
    }

    int total = nb_frames * frame_size;
    if (total < 120 || total > OPUS_MAX_SAMPLES) {
        return 0;
    }
    return total;
}

static int extract_opus_head(
    const vlc_decoder_t *dec,
    uint8_t *out_head,
    size_t out_cap,
    size_t *out_len
) {
    const uint8_t *extra = (const uint8_t *)dec->fmt_in_p_extra;
    int extra_size = dec->fmt_in_i_extra;

    if (extra && extra_size >= 19 && memcmp(extra, "OpusHead", 8) == 0) {
        size_t copy_len = (size_t)extra_size;
        if (copy_len > out_cap) {
            return -1;
        }
        memcpy(out_head, extra, copy_len);
        *out_len = copy_len;
        return 0;
    }

    /* Check Xiph-laced Ogg extradata (num_packets, lacing bytes, packet bytes) */
    if (extra && extra_size >= 22) {
        uint8_t num_pkts = extra[0];
        if (num_pkts >= 1 && num_pkts <= 8) {
            size_t pos = 1;
            size_t first_len = 0;
            while (pos < (size_t)extra_size) {
                uint8_t b = extra[pos++];
                first_len += b;
                if (b < 255) {
                    break;
                }
            }
            if (first_len >= 19 && pos + first_len <= (size_t)extra_size &&
                memcmp(extra + pos, "OpusHead", 8) == 0) {
                if (first_len > out_cap) {
                    return -1;
                }
                memcpy(out_head, extra + pos, first_len);
                *out_len = first_len;
                return 0;
            }
        }
    }

    /* Fallback: synthesize minimal 19-byte OpusHead for 1 or 2 channel streams */
    uint8_t ch = dec->fmt_in_audio_channels;
    if (ch == 0) {
        ch = 2;
    }
    if (ch > 2) {
        return -1;
    }
    uint32_t rate = dec->fmt_in_audio_rate ? dec->fmt_in_audio_rate : OPUS_SAMPLE_RATE;
    memset(out_head, 0, 19);
    memcpy(out_head, "OpusHead", 8);
    out_head[8] = 1; /* version */
    out_head[9] = ch;
    out_head[12] = (uint8_t)(rate & 0xff);
    out_head[13] = (uint8_t)((rate >> 8) & 0xff);
    out_head[14] = (uint8_t)((rate >> 16) & 0xff);
    out_head[15] = (uint8_t)((rate >> 24) & 0xff);
    *out_len = 19;
    return 0;
}

static OSStatus opus_input_data_proc(
    AudioConverterRef converter,
    UInt32 *io_number_data_packets,
    AudioBufferList *io_data,
    AudioStreamPacketDescription **out_data_packet_description,
    void *in_user_data
) {
    (void)converter;
    opus_packet_ctx_t *ctx = (opus_packet_ctx_t *)in_user_data;
    if (ctx->consumed || *io_number_data_packets == 0) {
        *io_number_data_packets = 0;
        io_data->mBuffers[0].mData = NULL;
        io_data->mBuffers[0].mDataByteSize = 0;
        return kNeedMoreData;
    }
    ctx->consumed = 1;
    *io_number_data_packets = 1;
    io_data->mBuffers[0].mData = (void *)ctx->data;
    io_data->mBuffers[0].mDataByteSize = ctx->size;
    if (out_data_packet_description) {
        ctx->desc.mStartOffset = 0;
        ctx->desc.mVariableFramesInPacket = ctx->frames;
        ctx->desc.mDataByteSize = ctx->size;
        *out_data_packet_description = &ctx->desc;
    }
    return noErr;
}

static void FlushDecoder(vlc_decoder_t *dec) {
    genericui_opus_sys_t *sys = (genericui_opus_sys_t *)dec->p_sys;
    if (!sys) {
        return;
    }
    if (sys->converter) {
        AudioConverterReset(sys->converter);
    }
    sys->api.date_Set(&sys->end_date, VLC_TS_INVALID);
}

static int DecodeAudio(vlc_decoder_t *dec, vlc_block_t *block) {
    genericui_opus_sys_t *sys = (genericui_opus_sys_t *)dec->p_sys;
    if (!block) {
        return VLCDEC_SUCCESS;
    }
    if (!sys || !sys->converter) {
        block->pf_release(block);
        return VLCDEC_SUCCESS;
    }

    if (block->i_flags & (BLOCK_FLAG_DISCONTINUITY | BLOCK_FLAG_CORRUPTED)) {
        FlushDecoder(dec);
        if (block->i_flags & BLOCK_FLAG_CORRUPTED) {
            block->pf_release(block);
            return VLCDEC_SUCCESS;
        }
    }

    if (block->i_pts > VLC_TS_INVALID && block->i_pts != sys->api.date_Get(&sys->end_date)) {
        sys->api.date_Set(&sys->end_date, block->i_pts);
    }
    if (sys->api.date_Get(&sys->end_date) == VLC_TS_INVALID) {
        block->pf_release(block);
        return VLCDEC_SUCCESS;
    }

    if (!block->p_buffer || block->i_buffer == 0) {
        block->pf_release(block);
        return VLCDEC_SUCCESS;
    }

    int spp = opus_packet_get_nb_samples(block->p_buffer, block->i_buffer);
    if (spp <= 0 || spp > OPUS_MAX_SAMPLES) {
        block->pf_release(block);
        return VLCDEC_SUCCESS;
    }

    int channels = sys->channels;
    AudioBufferList abl;
    abl.mNumberBuffers = 1;
    abl.mBuffers[0].mNumberChannels = (UInt32)channels;
    abl.mBuffers[0].mDataByteSize = (UInt32)((size_t)spp * (size_t)channels * sizeof(float));
    abl.mBuffers[0].mData = sys->scratch_pcm;

    UInt32 out_frames = (UInt32)spp;
    opus_packet_ctx_t ctx;
    ctx.data = block->p_buffer;
    ctx.size = (UInt32)block->i_buffer;
    ctx.frames = (UInt32)spp;
    ctx.consumed = 0;
    memset(&ctx.desc, 0, sizeof(ctx.desc));

    OSStatus status = AudioConverterFillComplexBuffer(
        sys->converter,
        opus_input_data_proc,
        &ctx,
        &out_frames,
        &abl,
        NULL
    );

    if ((status != noErr && status != kNeedMoreData) || out_frames == 0) {
        block->pf_release(block);
        return VLCDEC_SUCCESS;
    }

    /*
     * CRITICAL FIX for upstream VLC 3.0.x modules/codec/opus.c heap buffer over-read:
     * Never expand valid sample count beyond the actual decoded frame count (out_frames <= spp).
     * FFmpeg Matroska/WebM muxers emit BlockDuration=21ms (1008 samples) on 20ms (960-sample)
     * Opus packets; upstream VLC reads 48 stereo float32 samples past the end of its buffer,
     * injecting heap garbage (1e+23..3e+38 / NaN / Inf) that manifests as loud clicking.
     */
    int decoded = (int)out_frames;
    if (decoded > spp) {
        decoded = spp;
    }

    int start_trim = 0;
    if (block->i_nb_samples > 0 && (int)block->i_nb_samples < decoded) {
        start_trim = decoded - (int)block->i_nb_samples;
    }
    int valid = decoded - start_trim;

    if (block->i_length > 0) {
        int dur_samples = (int)(((block->i_length + (CLOCK_FREQ / OPUS_SAMPLE_RATE)) * OPUS_SAMPLE_RATE) / CLOCK_FREQ);
        if (dur_samples > 0 && dur_samples < valid) {
            valid = dur_samples;
        }
    }

    if (valid <= 0) {
        block->pf_release(block);
        return VLCDEC_SUCCESS;
    }

    if (dec->fmt_in_cat != AUDIO_ES || !dec->pf_update_format || dec->pf_update_format(dec) != 0) {
        block->pf_release(block);
        return VLCDEC_SUCCESS;
    }

    vlc_block_t *out = sys->api.decoder_NewAudioBuffer(dec, valid);
    if (!out || !out->p_buffer) {
        if (out) {
            out->pf_release(out);
        }
        block->pf_release(block);
        return VLCDEC_SUCCESS;
    }

    size_t sample_count = (size_t)valid * (size_t)channels;
    const float *src = sys->scratch_pcm + (size_t)start_trim * (size_t)channels;
    float *dst = (float *)out->p_buffer;
    float gain = sys->gain_scale;
    if (gain == 1.0f) {
        for (size_t i = 0; i < sample_count; i++) {
            float v = src[i];
            dst[i] = isfinite(v) ? v : 0.0f;
        }
    } else {
        for (size_t i = 0; i < sample_count; i++) {
            float v = src[i] * gain;
            dst[i] = isfinite(v) ? v : 0.0f;
        }
    }

    size_t out_bytes = sample_count * sizeof(float);
    if (sys->reorder_count > 0 && sys->api.aout_ChannelReorder) {
        sys->api.aout_ChannelReorder(out->p_buffer, out_bytes, (uint8_t)channels, sys->chan_table, VLC_CODEC_FL32);
    }

    out->i_buffer = out_bytes;
    out->i_nb_samples = (unsigned)valid;
    out->i_pts = sys->api.date_Get(&sys->end_date);
    out->i_length = sys->api.date_Increment(&sys->end_date, (uint32_t)valid) - out->i_pts;

    if (dec->pf_queue_audio) {
        dec->pf_queue_audio(dec, out);
    } else {
        out->pf_release(out);
    }

    block->pf_release(block);
    return VLCDEC_SUCCESS;
}

static int OpenDecoder(vlc_decoder_t *dec) {
    if (!dec || dec->fmt_in_codec != VLC_CODEC_OPUS) {
        return VLC_EGENERIC;
    }

    vlc_core_api_t api;
    if (vlc_core_resolve_api(&api) != 0) {
        return VLC_EGENERIC;
    }

    uint8_t opus_head[256];
    size_t head_len = 0;
    if (extract_opus_head(dec, opus_head, sizeof(opus_head), &head_len) != 0) {
        return VLC_EGENERIC;
    }

    int channels = opus_head[9];
    int mapping_family = opus_head[18];
    if (channels < 1 || channels > OPUS_MAX_CHANNELS) {
        return VLC_EGENERIC;
    }
    if (mapping_family == 0 && channels > 2) {
        return VLC_EGENERIC;
    }
    if (mapping_family != 0 && mapping_family != 1) {
        /* Fall back to upstream libopus_plugin.dylib for Ambisonics (2/3) or exotic mappings */
        return VLC_EGENERIC;
    }

    int16_t gain_q78 = (int16_t)((uint16_t)opus_head[16] | ((uint16_t)opus_head[17] << 8));
    float gain_scale = (gain_q78 != 0) ? powf(10.0f, (float)gain_q78 / (256.0f * 20.0f)) : 1.0f;

    AudioStreamBasicDescription in_desc;
    memset(&in_desc, 0, sizeof(in_desc));
    in_desc.mSampleRate = (Float64)OPUS_SAMPLE_RATE;
    in_desc.mFormatID = kAudioFormatOpus;
    in_desc.mChannelsPerFrame = (UInt32)channels;
    in_desc.mFramesPerPacket = 0;

    AudioStreamBasicDescription out_desc;
    memset(&out_desc, 0, sizeof(out_desc));
    out_desc.mSampleRate = (Float64)OPUS_SAMPLE_RATE;
    out_desc.mFormatID = kAudioFormatLinearPCM;
    out_desc.mFormatFlags = kAudioFormatFlagIsFloat | kAudioFormatFlagIsPacked;
    out_desc.mBitsPerChannel = 32;
    out_desc.mChannelsPerFrame = (UInt32)channels;
    out_desc.mFramesPerPacket = 1;
    out_desc.mBytesPerFrame = (UInt32)(channels * (int)sizeof(float));
    out_desc.mBytesPerPacket = (UInt32)(channels * (int)sizeof(float));

    AudioConverterRef converter = NULL;
    OSStatus st = AudioConverterNew(&in_desc, &out_desc, &converter);
    if (st != noErr || !converter) {
        return VLC_EGENERIC;
    }

    OSStatus cst = AudioConverterSetProperty(
        converter,
        kAudioConverterDecompressionMagicCookie,
        (UInt32)head_len,
        opus_head
    );
    if (cst != noErr && channels > 2) {
        AudioConverterDispose(converter);
        return VLC_EGENERIC;
    }

    genericui_opus_sys_t *sys = (genericui_opus_sys_t *)calloc(1, sizeof(*sys));
    if (!sys) {
        AudioConverterDispose(converter);
        return VLC_ENOMEM;
    }

    sys->scratch_pcm = (float *)calloc((size_t)OPUS_MAX_SAMPLES * (size_t)channels, sizeof(float));
    if (!sys->scratch_pcm) {
        free(sys);
        AudioConverterDispose(converter);
        return VLC_ENOMEM;
    }

    sys->api = api;
    sys->converter = converter;
    sys->channels = channels;
    sys->gain_scale = gain_scale;

    dec->fmt_out_codec = VLC_CODEC_FL32;
    dec->fmt_out_audio_rate = OPUS_SAMPLE_RATE;
    dec->fmt_out_audio_channels = (uint8_t)channels;
    dec->fmt_out_audio_physical_channels = (uint16_t)pi_channels_maps[channels];

    if (channels >= 3 && api.aout_CheckChannelReorder) {
        sys->reorder_count = api.aout_CheckChannelReorder(
            pi_opus_in_channels[channels - 3],
            NULL,
            pi_channels_maps[channels],
            sys->chan_table
        );
    }

    api.date_Init(&sys->end_date, OPUS_SAMPLE_RATE, 1);
    api.date_Set(&sys->end_date, VLC_TS_INVALID);

    dec->p_sys = sys;
    dec->pf_decode = DecodeAudio;
    dec->pf_packetize = NULL;
    dec->pf_flush = FlushDecoder;

    if (api.vlc_Log) {
        api.vlc_Log(
            dec,
            VLC_MSG_DBG,
            "genericui_opus",
            __FILE__,
            __LINE__,
            __func__,
            "GenericUI AudioToolbox Opus decoder opened (%d ch, gain=%.3f)",
            channels,
            (double)gain_scale
        );
    }

    return VLC_SUCCESS;
}

static void CloseDecoder(vlc_decoder_t *dec) {
    if (!dec) {
        return;
    }
    genericui_opus_sys_t *sys = (genericui_opus_sys_t *)dec->p_sys;
    if (!sys) {
        return;
    }
    if (sys->converter) {
        AudioConverterDispose(sys->converter);
        sys->converter = NULL;
    }
    free(sys->scratch_pcm);
    free(sys);
    dec->p_sys = NULL;
}

__attribute__((visibility("default")))
int vlc_entry__3_0_0f(vlc_set_cb vlc_set, void *opaque) {
    void *module = NULL;
    if (vlc_set(opaque, NULL, VLC_MODULE_CREATE, &module) != 0) {
        return -1;
    }
    if (vlc_set(opaque, module, VLC_MODULE_NAME, "genericui_opus") != 0) {
        return -1;
    }
    if (vlc_set(opaque, module, VLC_MODULE_DESCRIPTION, "GenericUI macOS AudioToolbox Opus decoder") != 0) {
        return -1;
    }
    if (vlc_set(opaque, module, VLC_MODULE_CAPABILITY, "audio decoder") != 0) {
        return -1;
    }
    if (vlc_set(opaque, module, VLC_MODULE_SCORE, 150) != 0) {
        return -1;
    }
    if (vlc_set(opaque, module, VLC_MODULE_SHORTNAME, "GenericUI Opus") != 0) {
        return -1;
    }
    if (vlc_set(opaque, module, VLC_MODULE_CB_OPEN, "OpenDecoder", (void *)OpenDecoder) != 0) {
        return -1;
    }
    if (vlc_set(opaque, module, VLC_MODULE_CB_CLOSE, "CloseDecoder", (void *)CloseDecoder) != 0) {
        return -1;
    }
    return 0;
}

__attribute__((visibility("default")))
const char *vlc_entry_copyright__3_0_0f(void) {
    return "Copyright (C) NexusTools / GenericUI";
}

__attribute__((visibility("default")))
const char *vlc_entry_license__3_0_0f(void) {
    return "Licensed under the terms of the GNU Lesser General Public License, version 2.1 or later.";
}

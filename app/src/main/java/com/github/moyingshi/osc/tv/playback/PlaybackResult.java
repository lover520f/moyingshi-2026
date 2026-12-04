package com.github.moyingshi.osc.tv.playback;

import com.github.moyingshi.osc.tv.bean.Result;

public record PlaybackResult<T>(T request, Result result) {
}

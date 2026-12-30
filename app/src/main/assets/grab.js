(async () => {
  if (window.__grabbing || !/tiktok\.com$/.test(location.hostname)) return;
  window.__grabbing = true;
  const sleep = ms => new Promise(r => setTimeout(r, ms));
  const api = async (path, q) => {
    const r = await fetch(path + '?' + new URLSearchParams({aid: '1988', ...q}), {credentials: 'include'});
    const t = await r.text();
    if (!t) throw new Error('blocked');
    return JSON.parse(t);
  };
  const best = v => {
    const h264 = (v.bitrateInfo || []).filter(b => /h264/i.test(b.CodecType || ''))
      .sort((a, b) => b.Bitrate - a.Bitrate)[0];
    const list = h264 ? h264.PlayAddr.UrlList : [];
    return list[list.length - 1] || v.playAddr || v.downloadAddr;
  };
  const video = i => ({id: i.id, title: i.desc || 'Video', url: best(i.video || {})});
  try {
    await sleep(2500);
    let m = location.pathname.match(/\/(playlist|collection)\/(.*?)-?(\d{10,})\/?$/);
    let kind = m && m[1], id = m && m[3], single = null;
    let title = m ? decodeURIComponent(m[2]).replace(/-/g, ' ') : '';
    if (!m) {
      const el = document.getElementById('__UNIVERSAL_DATA_FOR_REHYDRATION__');
      const d = el && JSON.parse(el.textContent).__DEFAULT_SCOPE__['webapp.video-detail'];
      single = d && d.itemInfo && d.itemInfo.itemStruct;
      if (!single) throw new Error('link');
      id = single.playlistId;
      kind = id ? 'playlist' : null;
    }
    let cover = '', videos = [];
    if (kind) {
      if (kind === 'playlist') {
        try {
          const info = (await api('/api/mix/detail/', {mixId: id})).mixInfo;
          title = info.name || info.mixName || title;
          cover = info.cover || info.mixCover || '';
          if (typeof cover !== 'string') cover = (cover.url_list || cover.urlList || [''])[0];
        } catch (e) {}
      }
      let cursor = 0;
      for (let page = 0; page < 60; page++) {
        const q = {cursor: String(cursor), count: '30'};
        q[kind === 'playlist' ? 'mixId' : 'collectionId'] = id;
        if (kind === 'collection') q.sourceType = '113';
        const data = await api(kind === 'playlist' ? '/api/mix/item_list/' : '/api/collection/item_list/', q);
        videos.push(...(data.itemList || []).map(video));
        if (!data.hasMore || Number(data.cursor) <= cursor) break;
        cursor = Number(data.cursor);
        await sleep(400);
      }
    } else {
      id = single.id;
      title = single.desc || 'Single video';
      videos = [video(single)];
      cover = single.video.cover;
    }
    videos = videos.filter(v => v.url);
    if (!videos.length) throw new Error('empty');
    if (!cover && single) cover = single.video.cover;
    if (!cover) {
      const og = document.querySelector('meta[property="og:image"]');
      cover = og ? og.content : '';
    }
    Grab.result(JSON.stringify({id, title: title || 'Playlist', cover, videos}));
  } catch (e) {
    window.__grabbing = false;
    if (e.message === 'link') Grab.error('This link is not a playlist or video. Copy the playlist link from TikTok.');
    else Grab.error('TikTok blocked or returned nothing. Try again in a minute.');
  }
})();

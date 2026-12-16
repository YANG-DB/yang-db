#!/usr/bin/env python3
"""Read every hit of an OpenSearch index (or pattern) with a scroll, and always clear the scroll (Q54).

The e2e scripts used to read the stored documents with scrolls they never cleared: each stayed open on the cluster
for its 2 minute keep-alive, one context per shard, against search.max_open_scroll_context. A page the cluster
refuses with 429 (Too Many Requests, which OpenSearch means as "retry later") is retried a few times, and its reason
is printed, so the log says what was refused. Python 3 standard library only.
"""
import json, sys, time, urllib.error

RETRIES = 3


def reason(e):
    """The OpenSearch error type and reason of an HTTPError, short; '' when the body has none."""
    try:
        body = json.loads(e.read().decode(errors="replace") or "{}")
    except (ValueError, OSError):
        return ""
    err = body.get("error") if isinstance(body, dict) else None
    if not isinstance(err, dict):
        return str(err or "")[:200]
    cause = (err.get("root_cause") or [err])[0]
    return f"{cause.get('type', '')}: {cause.get('reason', '')}"[:300]


def _call(http, method, url, body, retries, sleep, out):
    for attempt in range(retries + 1):
        try:
            return http(method, url, body)
        except urllib.error.HTTPError as e:
            if e.code != 429 or attempt == retries:
                raise
            why = reason(e)
            print(f"  429 on {method} {url.split('?')[0]} ({why or 'no reason given'}); retry {attempt + 1} of {retries}",
                  file=out)
            sleep(2 ** (attempt + 1))


def scroll_hits(http, os_url, index, query=None, size=5000, keep="2m", retries=RETRIES, sleep=time.sleep,
                out=sys.stderr):
    """Every hit (the whole hit, _id and _source) of `index`, page by page. `http(method, url, body)` returns the
    parsed JSON (load_tutorial.http). The scroll is cleared when the hits end, on an error, and when the caller
    stops early."""
    r = _call(http, "POST", f"{os_url}/{index}/_search?scroll={keep}&size={size}",
              {"query": query or {"match_all": {}}}, retries, sleep, out)
    scroll_id = r.get("_scroll_id")
    try:
        while r["hits"]["hits"]:
            yield from r["hits"]["hits"]
            r = _call(http, "POST", f"{os_url}/_search/scroll", {"scroll": keep, "scroll_id": scroll_id},
                      retries, sleep, out)
            scroll_id = r.get("_scroll_id") or scroll_id
    finally:
        if scroll_id:
            try:
                http("DELETE", f"{os_url}/_search/scroll", {"scroll_id": [scroll_id]})
            except (urllib.error.URLError, OSError, ValueError):
                pass  # the cluster drops it when its keep-alive ends

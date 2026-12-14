"""Termux: python tools/probe_vyom_nvidia.py. No app data or screen capture."""
import base64
import getpass
import http.client
import json
import os
import secrets
import struct
import sys
import zlib

HOST = 'integrate.api.nvidia.com'
ULTRA = 'nvidia/nemotron-3-ultra-550b-a55b'
SUPER = 'nvidia/nemotron-3.5-super-vl-120b-a12b'


def image_prompt():
    def chunk(kind, body):
        return struct.pack('>I', len(body)) + kind + body + struct.pack('>I', zlib.crc32(kind + body))

    expected, rgb = secrets.choice([('red', b'\xff\0\0'), ('green', b'\0\xff\0'), ('blue', b'\0\0\xff')])
    png = (b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', 128, 128, 8, 2, 0, 0, 0))
           + chunk(b'IDAT', zlib.compress((b'\0' + rgb * 128) * 128)) + chunk(b'IEND', b''))
    return expected, [{'type': 'image_url', 'image_url': {'url': 'data:image/png;base64,' + base64.b64encode(png).decode()}},
                      {'type': 'text', 'text': 'Name the solid color in English. Reply with one word only.'}]


def probe(key, model, expected, content):
    conn = http.client.HTTPSConnection(HOST, timeout=90)
    status = 'no HTTP response'
    try:
        headers = {'Content-Type': 'application/json'}
        if key:
            headers['Authorization'] = 'Bearer ' + key
        payload = {'model': model, 'stream': False, 'max_tokens': 4096,
                   'messages': [{'role': 'user', 'content': content}]}
        conn.request('POST', '/v1/chat/completions', json.dumps(payload), headers)
        response = conn.getresponse()
        status = f'HTTP {response.status}'
        if response.status != 200:
            print(model, status, 'FAIL')
            return False
        data = json.loads(response.read())
        match = data.get('model', '').lower() == model
        reply = data['choices'][0]['message']['content'].strip().lower().rstrip('.')
        ok = match and reply == expected
        print(model, status, f'model_match={match} reply_match={reply == expected}', 'PASS' if ok else 'FAIL')
        return ok
    except (OSError, http.client.HTTPException, KeyError, IndexError, TypeError, ValueError, AttributeError) as exc:
        print(model, status, 'FAIL', type(exc).__name__)
        return False
    finally:
        conn.close()


if __name__ == '__main__':
    token = os.environ.get('NVIDIA_API_KEY', '')
    if not token and sys.stdin.isatty():
        token = getpass.getpass('NVIDIA key (local only, hidden): ').strip()
    if not token:
        print('No local API key: unauthenticated connectivity test only.')
    text = probe(token, ULTRA, 'ok', 'Reply only OK')
    vision = probe(token, SUPER, *image_prompt())
    sys.exit(0 if token and text and vision else 1)

"""Gets a Google Calendar refresh token for one PantryPilot user (default 1) and writes ~/.pantrypilot-google.env.

Needs the OAuth client JSON downloaded from Google Cloud (Web application client with the redirect
URI http://localhost:8765/callback). The file is replaced each run. Nothing secret is printed.
Testing-mode tokens last 7 days.

    python3 scripts/google_token.py ~/Downloads/client_secret_*.json [user-id]
"""
import http.server, json, os, secrets, sys, urllib.parse, urllib.request, webbrowser

user = sys.argv[2] if len(sys.argv) > 2 else "1"

client = next(iter(json.load(open(sys.argv[1])).values()))
redirect = "http://localhost:8765/callback"
scope = "https://www.googleapis.com/auth/calendar.events.owned"
state = secrets.token_urlsafe(16)
url = client["auth_uri"] + "?" + urllib.parse.urlencode({
    "client_id": client["client_id"], "redirect_uri": redirect, "response_type": "code",
    "scope": scope, "access_type": "offline", "prompt": "consent", "state": state})
result = {}

class Handler(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        q = urllib.parse.parse_qs(urllib.parse.urlparse(self.path).query)
        if q.get("state", [""])[0] == state:
            result["code"] = q.get("code", [None])[0]
            result["error"] = q.get("error", [None])[0]
        self.send_response(200)
        self.send_header("Content-Type", "text/plain")
        self.end_headers()
        self.wfile.write(b"PantryPilot: you can close this tab.")
    def log_message(self, *a):
        pass

server = http.server.HTTPServer(("127.0.0.1", 8765), Handler)
webbrowser.open(url)
print("Browser opened. Sign in and click Allow...", flush=True)
while "code" not in result and "error" not in result:
    server.handle_request()
if not result.get("code"):
    sys.exit("Google returned: " + str(result.get("error")))
body = urllib.parse.urlencode({
    "code": result["code"], "client_id": client["client_id"], "client_secret": client["client_secret"],
    "redirect_uri": redirect, "grant_type": "authorization_code"}).encode()
tokens = json.load(urllib.request.urlopen(client["token_uri"], body))
if "refresh_token" not in tokens:
    sys.exit("No refresh token returned")
path = os.path.expanduser("~/.pantrypilot-google.env")
fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
with os.fdopen(fd, "w") as f:
    f.write('export PANTRYPILOT_GOOGLE_CLIENT_ID="%s"\n' % client["client_id"])
    f.write('export PANTRYPILOT_GOOGLE_CLIENT_SECRET="%s"\n' % client["client_secret"])
    f.write('export PANTRYPILOT_GOOGLE_REFRESH_TOKEN_%s="%s"\n' % (user, tokens["refresh_token"]))
os.chmod(path, 0o600)
print("Saved", path)

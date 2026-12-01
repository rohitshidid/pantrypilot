import 'package:flutter/material.dart';

import '../session.dart';
import '../widgets.dart';

class SignInScreen extends StatefulWidget {
  const SignInScreen({super.key, required this.session});

  final Session session;

  @override
  State<SignInScreen> createState() => _SignInScreenState();
}

class _SignInScreenState extends State<SignInScreen> {
  late final server = TextEditingController(text: widget.session.api.baseUrl);
  final name = TextEditingController();
  final email = TextEditingController();
  final password = TextEditingController();
  bool register = false;
  bool busy = false;

  Future<void> submit() async {
    setState(() => busy = true);
    await attempt(context, () => widget.session.signIn(server.text, email.text, password.text,
        registerName: register ? name.text : null));
    if (mounted) setState(() => busy = false);
  }

  Future<void> forgot() async {
    final api = widget.session.api..baseUrl = server.text.trim();
    final mail = TextEditingController(text: email.text);
    final sent = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Reset your password'),
        content: TextField(
            controller: mail,
            keyboardType: TextInputType.emailAddress,
            decoration: const InputDecoration(labelText: 'Email')),
        actions: [
          TextButton(onPressed: () => Navigator.pop(context, false), child: const Text('Cancel')),
          FilledButton(onPressed: () => Navigator.pop(context, true), child: const Text('Send code')),
        ],
      ),
    );
    if (sent != true || !mounted) return;
    if (!await attempt(context, () async => api.post('/api/auth/password-reset', {'email': mail.text.trim()}))) return;
    if (!mounted) return;
    final code = TextEditingController();
    final fresh = TextEditingController();
    final ok = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Enter the code'),
        content: Column(mainAxisSize: MainAxisSize.min, children: [
          const Text('If that email has an account, a code is on its way. It works for 30 minutes.'),
          TextField(controller: code, decoration: const InputDecoration(labelText: 'Code')),
          TextField(
              controller: fresh,
              obscureText: true,
              decoration: const InputDecoration(labelText: 'New password (8 or more characters)')),
        ]),
        actions: [
          TextButton(onPressed: () => Navigator.pop(context, false), child: const Text('Cancel')),
          FilledButton(onPressed: () => Navigator.pop(context, true), child: const Text('Set password')),
        ],
      ),
    );
    if (ok != true || !mounted) return;
    final changed = await attempt(
        context,
        () async => api.post('/api/auth/password-reset/confirm', {'code': code.text.trim(), 'password': fresh.text}),
        done: 'Password changed. Sign in with the new one.');
    if (changed) {
      email.text = mail.text.trim();
      password.clear();
    }
  }

  @override
  Widget build(BuildContext context) => Scaffold(
        body: SafeArea(
          child: Center(
            child: SingleChildScrollView(
              padding: const EdgeInsets.all(24),
              child: ConstrainedBox(
                constraints: const BoxConstraints(maxWidth: 420),
                child: AutofillGroup(
                  child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: [
                    Icon(Icons.kitchen, size: 56, color: Theme.of(context).colorScheme.primary),
                    const SizedBox(height: 8),
                    Text('PantryPilot', textAlign: TextAlign.center, style: Theme.of(context).textTheme.headlineMedium),
                    const SizedBox(height: 24),
                    if (register) ...[
                      TextField(controller: name, decoration: const InputDecoration(labelText: 'Your name')),
                      const SizedBox(height: 12),
                    ],
                    TextField(
                      controller: email,
                      keyboardType: TextInputType.emailAddress,
                      autofillHints: const [AutofillHints.email],
                      decoration: const InputDecoration(labelText: 'Email'),
                    ),
                    const SizedBox(height: 12),
                    TextField(
                      controller: password,
                      obscureText: true,
                      autofillHints: [register ? AutofillHints.newPassword : AutofillHints.password],
                      decoration: InputDecoration(labelText: register ? 'Password (8 or more characters)' : 'Password'),
                      onSubmitted: (_) => submit(),
                    ),
                    const SizedBox(height: 20),
                    FilledButton(
                      onPressed: busy ? null : submit,
                      child: Text(register ? 'Create account' : 'Sign in'),
                    ),
                    TextButton(
                      onPressed: () => setState(() => register = !register),
                      child: Text(register ? 'I already have an account' : 'Create an account'),
                    ),
                    if (!register) TextButton(onPressed: forgot, child: const Text('Forgot password?')),
                    const SizedBox(height: 16),
                    ExpansionTile(
                      title: const Text('Server'),
                      children: [
                        TextField(
                          controller: server,
                          keyboardType: TextInputType.url,
                          decoration: const InputDecoration(
                              labelText: 'Server address', helperText: 'The simulator reaches your Mac at localhost'),
                        ),
                      ],
                    ),
                  ]),
                ),
              ),
            ),
          ),
        ),
      );
}

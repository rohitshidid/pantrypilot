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

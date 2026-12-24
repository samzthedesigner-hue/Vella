package com.luminalabs.Vella;

class Providers {
    // name, key page, allowed domains, validation URL, auth header
    static final String[][] ALL = {
      {"GitHub","https://github.com/settings/personal-access-tokens/new","github.com","https://api.github.com/user","Authorization"},
      {"GitLab","https://gitlab.com/-/user_settings/personal_access_tokens","gitlab.com","https://gitlab.com/api/v4/user","Authorization"},
      {"Hugging Face","https://huggingface.co/settings/tokens","huggingface.co","https://huggingface.co/api/whoami-v2","Authorization"},
      {"OpenAI","https://platform.openai.com/api-keys","openai.com","https://api.openai.com/v1/models","Authorization"},
      {"Anthropic","https://platform.claude.com/settings/keys","claude.com,claude.ai,anthropic.com","https://api.anthropic.com/v1/models","x-api-key"},
      {"Gemini","https://aistudio.google.com/apikey","","https://generativelanguage.googleapis.com/v1beta/models","x-goog-api-key"},
      {"Groq","https://console.groq.com/keys","groq.com","https://api.groq.com/openai/v1/models","Authorization"},
      {"ElevenLabs","https://elevenlabs.io/app/settings/api-keys","elevenlabs.io","https://api.elevenlabs.io/v1/user","xi-api-key"},
      {"Cloudflare","https://dash.cloudflare.com/profile/api-tokens","cloudflare.com","https://api.cloudflare.com/client/v4/user/tokens/verify","Authorization"},
      {"Supabase","https://supabase.com/dashboard/account/tokens","supabase.com","https://api.supabase.com/v1/projects","Authorization"},
      {"Render","https://dashboard.render.com/u/settings#api-keys","render.com","https://api.render.com/v1/owners","Authorization"},
      {"Vercel","https://vercel.com/account/settings/tokens","vercel.com","https://api.vercel.com/v2/user","Authorization"},
      {"SendGrid","https://app.sendgrid.com/settings/api_keys","sendgrid.com,twilio.com","https://api.sendgrid.com/v3/scopes","Authorization"},
      {"Stripe","https://dashboard.stripe.com/apikeys","stripe.com","https://api.stripe.com/v1/balance","Authorization"}
    };
}

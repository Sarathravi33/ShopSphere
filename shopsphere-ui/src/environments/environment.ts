export const environment = {
  production: true,
  // Placeholder for a real deployment target, which doesn't exist yet for this
  // learning project (see README.md: no CI/cloud deployment target). Whatever serves
  // the built app in a real environment must either serve api-gateway same-origin or
  // have api-gateway emit real CORS headers — there is no dev-server proxy to lean on
  // once this configuration is in use.
  gatewayBaseUrl: 'http://localhost:8081',
};

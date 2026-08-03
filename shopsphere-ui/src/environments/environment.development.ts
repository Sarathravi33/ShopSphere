export const environment = {
  production: false,
  // Empty on purpose: requests stay relative (e.g. "/catalog-service/api/products") so
  // they hit the Angular dev-server's own origin, which proxy.conf.json forwards to
  // api-gateway (:8081) server-side. Prefixing an absolute host here would send the
  // browser straight to :8081 on its own origin and hit CORS, since api-gateway has no
  // CORS configuration today (see ui-implementation-plan.md §2).
  gatewayBaseUrl: '',
};

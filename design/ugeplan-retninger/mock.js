/* Kun til mockups: vælg tilstand via URL, fx ?billeder=nej, ?vaelg, ?tema=dark.
   Tryk på en dag åbner ret-vælgeren; luk-knappen og baggrunden lukker den. */
(function () {
  var p = new URLSearchParams(location.search), r = document.documentElement;
  if (p.get('billeder') === 'nej') r.classList.add('no-img');
  if (p.has('vaelg')) r.classList.add('picker-open');
  if (p.get('tema')) r.dataset.theme = p.get('tema');
  document.addEventListener('click', function (e) {
    if (e.target.closest('[data-open]')) { e.preventDefault(); r.classList.add('picker-open'); }
    if (e.target.closest('[data-close]')) { e.preventDefault(); r.classList.remove('picker-open'); }
  });
  document.addEventListener('keydown', function (e) {
    if (e.key === 'Escape') r.classList.remove('picker-open');
  });
})();

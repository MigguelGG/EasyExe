# EasyExe — instruções de documentação

- O site técnico EasyExe DevDocks fica em `docs/index.html` e `docs/styles.css`; não confundir com a landing page.
- A cada nova versão do aplicativo (mudança de versionName/versionCode), acrescente a entrada no topo do changelog, na mesma alteração, antes de publicar a release.
- Use apenas evidências do histórico Git, diffs, README, relatórios de testes e releases efetivamente disponíveis. Inclua a versão, data, commit e links de origem.
- Separe Adicionado, Corrigido, Experimental e Pendente conforme aplicável. Não invente correções ou resultados para preencher seções.
- Distinga execução simulada, teste no host/QEMU, teste em dispositivo físico e programa Windows realmente executado. Nunca declare testes não realizados como aprovados.
- Atualize o Roadmap somente quando os registros do projeto justificarem a mudança. Não prometa datas ou compatibilidade sem validação.
- Preserve o layout estático em português: fundo #190E29, texto #FFFFFF, JetBrains Mono local, alinhamento à esquerda; sem ícones, cards, gradientes, sombras ou animações.
- Use caminhos relativos para os recursos (compatíveis com /EasyExe/ no GitHub Pages). Preserve `docs/.nojekyll` e a licença da fonte.
- Mantenha a publicação pelo GitHub Pages em `main` / `docs`. Mudanças de documentação não devem alterar app Android, módulos nativos ou landing page.
- Consulte o histórico e valide links, HTML e CSS antes do commit. Não compile o Android só para validar mudanças no DevDocks.

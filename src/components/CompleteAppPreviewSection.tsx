import React, { useEffect, useState } from 'react';
import {
  ArrowLeft,
  Bell,
  Check,
  CheckCircle2,
  ChevronRight,
  Code,
  FileText,
  Home,
  Layers,
  ListTodo,
  LogOut,
  Menu,
  Moon,
  Plus,
  Send,
  ShieldCheck,
  Smartphone,
  Sun,
  Trash2,
  User,
  X
} from 'lucide-react';
import { KairoMark } from './KairoMark';

type RouteName = 'login' | 'dashboard' | 'tasks' | 'form' | 'profile';
type Lang = 'pt' | 'en';

interface Task {
  id: string;
  titleKey?: 'default1' | 'default2' | 'default3' | 'default4';
  title: string;
  done: boolean;
}

type LoginFeedbackCode = '' | 'invalidEmail' | 'invalidPassword';
type FormStatusCode = '' | 'errName' | 'errTerms' | 'submitted' | 'fabQuick';

interface CompleteAppPreviewSectionProps {
  lang?: Lang;
}

export function CompleteAppPreviewSection({ lang }: CompleteAppPreviewSectionProps) {
  const [currentRoute, setCurrentRoute] = useState<RouteName>('login');
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [activeCodeTab, setActiveCodeTab] = useState<'routes' | 'shell' | 'dashboard' | 'tasks' | 'form' | 'profile' | 'css' | 'activity'>('routes');

  // Login & App state
  const [loginEmail, setLoginEmail] = useState('abilio@kairo.dev');
  const [loginPassword, setLoginPassword] = useState('master123');
  const [rememberMe, setRememberMe] = useState(true);
  const [appDarkMode, setAppDarkMode] = useState(true);
  const [appLang, setAppLang] = useState<Lang>(lang ?? 'pt');
  const [loginEnv, setLoginEnv] = useState<'prod' | 'staging' | 'local'>('prod');
  const [loginFeedbackCode, setLoginFeedbackCode] = useState<LoginFeedbackCode>('');
  const [isAuthenticating, setIsAuthenticating] = useState(false);

  useEffect(() => {
    if (lang) {
      setAppLang(lang);
    }
  }, [lang]);

  // Tasks state
  const [newTaskInput, setNewTaskInput] = useState('');
  const [tasks, setTasks] = useState<Task[]>([
    { id: '1', titleKey: 'default1', title: '', done: true },
    { id: '2', titleKey: 'default2', title: '', done: true },
    { id: '3', titleKey: 'default3', title: '', done: false },
    { id: '4', titleKey: 'default4', title: '', done: false },
  ]);

  // Form state
  const [formName, setFormName] = useState('Abílio DevMaster');
  const [formEmail, setFormEmail] = useState('abilio@kairo.dev');
  const [formCategory, setFormCategory] = useState('Arquitetura');
  const [formBio, setFormBio] = useState('Engenheiro focado em UI declarativa de alta performance para Android e JVM.');
  const [formNotifications, setFormNotifications] = useState(true);
  const [formTerms, setFormTerms] = useState(true);
  const [formStatusCode, setFormStatusCode] = useState<FormStatusCode>('');
  const [submittedSnapshot, setSubmittedSnapshot] = useState<{ name: string; category: string }>({
    name: 'Abílio DevMaster',
    category: 'Arquitetura',
  });

  // Profile state
  const [profileTelemetry, setProfileTelemetry] = useState(true);
  const [notifCount, setNotifCount] = useState(3);

  const appT = {
    pt: {
      sectionBadge: 'App Completa Multi-Ecrãs · examples/login-slice',
      sectionHeading: 'Kairo Test Suite: Uma aplicação completa usando os 47 componentes.',
      sectionDescPrefix: 'Criada a partir da fatia de login, com navegação declarativa',
      sectionDescMid1: 'barras contextuais',
      sectionDescMid2: 'ação flutuante',
      sectionDescSuffix: 'formulário com validação e lista reativa com',
      deviceHint: 'Interaja diretamente: clique nos ecrãs, abra a gaveta lateral, adicione tarefas e envie formulários.',
      inspectorTitle: 'Arquitetura Declarativa & XML dos 47 Widgets',
      validatedBadge: 'Validado pelo SemanticIRValidator',
      decoupledNavTitle: 'Navegação Desacoplada',
      decoupledNavDesc: 'Transições fade e slide orquestradas pelo Router sem dependências visuais no código Java.',
      reconcileTitle: 'Reconciliação e StableKey',
      reconcileDesc: 'O componente <List> sincroniza adições e remoções emitindo apenas mutações pontuais para a camada Android.',
      suiteTitle: 'Kairo Suite',
      suiteSub: 'Ambiente de Teste Multi-Ecrãs',
      emailLabel: 'Email Corporativo',
      emailPlaceholder: 'utilizador@kairo.dev',
      passLabel: 'Palavra-passe',
      remember: 'Lembrar sessão',
      darkLabel: 'Escuro',
      lightLabel: 'Claro',
      envLabel: 'Ambiente de Execução',
      envProd: 'Produção (Live NDK)',
      envStaging: 'Homologação (FakeRenderer)',
      envLocal: 'Localhost (Android ART)',
      syncLabel: 'Sincronização do Grafo',
      loginBtn: 'Entrar no Sistema',
      loggingIn: 'A autenticar na JVM...',
      frameworkFooter: 'Kairo Framework v0.1 · 47 Widgets Registados',
      invalidEmail: 'Introduza um email válido.',
      invalidPassword: 'A palavra-passe precisa de pelo menos 6 caracteres.',
      openDrawerAria: 'Abrir gaveta',
      backAria: 'Voltar',
      dashTitle: 'Painel Geral',
      dashSub: 'Visão Executiva',
      tasksTitle: 'Tarefas & List Diff',
      tasksSub: (count: number) => `${count} itens com StableKey`,
      formTitle: 'Formulário & Validação',
      formSub: 'Campos tipados',
      profileTitle: 'Perfil de Utilizador',
      profileSub: 'Sessão Ativa',
      modulesHeader: 'Módulos',
      drawerTasks: 'Tarefas e Listas',
      drawerProfile: 'Perfil e Definições',
      activeGraph: 'Grafo de Cena Ativo',
      activeGraphDesc: '47 widgets sincronizados via IR sem reconciliações desnecessárias.',
      totalWidgets: 'Total Widgets',
      activeWidgets: '47 Ativos',
      pendingTasks: 'Tarefas Pendentes',
      ofLabel: 'de',
      quickActions: 'Ações Rápidas',
      viewTasks: 'Ver Tarefas',
      listDiffSub: 'List diff O(N)',
      formAction: 'Formulário',
      validatedFieldsSub: 'Campos validados',
      compliance: 'Conformidade Arquitetural',
      neutral100: '100% Neutro',
      complianceDescPre: 'Zero dependências de',
      complianceDescPost: 'ou UI nos 47 módulos do core.',
      newTaskPlaceholder: 'Nova tarefa com StableKey...',
      addBtn: 'Adicionar',
      itemsLabel: 'Itens',
      clearAll: 'Limpar tudo',
      noTasks: 'Nenhuma tarefa registada. Use o botão abaixo para criar.',
      deleteTaskAria: 'Apagar tarefa',
      default1: 'Validar arquitetura neutra (Zero platform imports)',
      default2: 'Testar TopBar, Drawer, NavBar e FAB em runtime',
      default3: 'Verificar reconciliação de List com StableKey',
      default4: 'Empacotar APK Android via Kairo CLI',
      fullName: 'Nome Completo',
      contactEmail: 'Email de Contacto',
      specArea: 'Área de Especialização',
      catArch: 'Arquitetura de Software',
      catBackend: 'Backend & Grafo Reativo',
      catFrontend: 'Frontend & SceneGraph',
      catMobile: 'Mobile NDK & Android',
      bioNotes: 'Biografia / Notas',
      notificationsAlerts: 'Alertas por Notificação',
      acceptTerms: 'Aceito os termos de conformidade',
      submitForm: 'Submeter Formulário',
      errName: 'Por favor indique o seu nome completo.',
      errTerms: 'É necessário aceitar os termos de conformidade.',
      formSubmitted: (name: string, category: string) => `Registo submetido com sucesso para ${name} (${category})!`,
      fabQuick: 'Ação rápida de validação acionada.',
      roleTitle: 'Engenheiro de Software',
      verifiedSession: 'Sessão Verificada',
      inMemoryDiag: 'Diagnóstico em Memória',
      interfaceLang: 'Idioma da Interface',
      logout: 'Terminar Sessão',
      homeTab: 'Início',
      tasksTab: 'Tarefas',
      formTab: 'Form',
      profileTab: 'Perfil',
    },
    en: {
      sectionBadge: 'Complete Multi-Screen App · examples/login-slice',
      sectionHeading: 'Kairo Test Suite: A complete app powered by all 47 widgets.',
      sectionDescPrefix: 'Built from the login slice, with declarative routing',
      sectionDescMid1: 'contextual chrome',
      sectionDescMid2: 'floating action',
      sectionDescSuffix: 'validated forms, and reactive lists with',
      deviceHint: 'Interact directly: tap tabs, open the side drawer, add tasks, and submit forms.',
      inspectorTitle: 'Declarative Architecture & 47-Widget XML',
      validatedBadge: 'Validated by SemanticIRValidator',
      decoupledNavTitle: 'Decoupled Navigation',
      decoupledNavDesc: 'Fade and slide transitions orchestrated by Router without UI toolkit dependencies in Java.',
      reconcileTitle: 'Reconciliation & StableKey',
      reconcileDesc: 'The <List> component syncs insertions and removals by emitting minimal targeted patches to Android.',
      suiteTitle: 'Kairo Suite',
      suiteSub: 'Multi-Screen Test Environment',
      emailLabel: 'Corporate Email',
      emailPlaceholder: 'user@kairo.dev',
      passLabel: 'Password',
      remember: 'Remember session',
      darkLabel: 'Dark',
      lightLabel: 'Light',
      envLabel: 'Execution Environment',
      envProd: 'Production (Live NDK)',
      envStaging: 'Staging (FakeRenderer)',
      envLocal: 'Localhost (Android ART)',
      syncLabel: 'Graph Synchronization',
      loginBtn: 'Sign In to System',
      loggingIn: 'Authenticating on JVM...',
      frameworkFooter: 'Kairo Framework v0.1 · 47 Registered Widgets',
      invalidEmail: 'Enter a valid email.',
      invalidPassword: 'Password requires at least 6 characters.',
      openDrawerAria: 'Open drawer',
      backAria: 'Back',
      dashTitle: 'Dashboard',
      dashSub: 'Executive Overview',
      tasksTitle: 'Tasks & List Diff',
      tasksSub: (count: number) => `${count} items with StableKey`,
      formTitle: 'Form & Validation',
      formSub: 'Typed fields',
      profileTitle: 'User Profile',
      profileSub: 'Active Session',
      modulesHeader: 'Modules',
      drawerTasks: 'Tasks & Lists',
      drawerProfile: 'Profile & Settings',
      activeGraph: 'Active Scene Graph',
      activeGraphDesc: '47 widgets synchronized via IR without unnecessary reconciliations.',
      totalWidgets: 'Total Widgets',
      activeWidgets: '47 Active',
      pendingTasks: 'Pending Tasks',
      ofLabel: 'of',
      quickActions: 'Quick Actions',
      viewTasks: 'View Tasks',
      listDiffSub: 'List diff O(N)',
      formAction: 'Form',
      validatedFieldsSub: 'Validated fields',
      compliance: 'Architectural Compliance',
      neutral100: '100% Neutral',
      complianceDescPre: 'Zero dependencies on',
      complianceDescPost: 'or UI toolkits across all 47 core modules.',
      newTaskPlaceholder: 'New task with StableKey...',
      addBtn: 'Add',
      itemsLabel: 'Items',
      clearAll: 'Clear all',
      noTasks: 'No tasks recorded. Use the button below to create one.',
      deleteTaskAria: 'Delete task',
      default1: 'Validate neutral architecture (Zero platform imports)',
      default2: 'Test TopBar, Drawer, NavBar and FAB at runtime',
      default3: 'Verify List reconciliation with StableKey',
      default4: 'Package Android APK via Kairo CLI',
      fullName: 'Full Name',
      contactEmail: 'Contact Email',
      specArea: 'Specialization Area',
      catArch: 'Software Architecture',
      catBackend: 'Backend & Reactive Graph',
      catFrontend: 'Frontend & SceneGraph',
      catMobile: 'Mobile NDK & Android',
      bioNotes: 'Bio / Notes',
      notificationsAlerts: 'Notification Alerts',
      acceptTerms: 'I accept the compliance terms',
      submitForm: 'Submit Form',
      errName: 'Please enter your full name.',
      errTerms: 'You must accept the compliance terms.',
      formSubmitted: (name: string, category: string) => `Registration submitted successfully for ${name} (${category})!`,
      fabQuick: 'Quick validation action triggered.',
      roleTitle: 'Software Engineer',
      verifiedSession: 'Verified Session',
      inMemoryDiag: 'In-Memory Diagnostics',
      interfaceLang: 'Interface Language',
      logout: 'Sign Out',
      homeTab: 'Home',
      tasksTab: 'Tasks',
      formTab: 'Form',
      profileTab: 'Profile',
    },
  }[appLang];

  const resolveLoginFeedback = () => {
    if (loginFeedbackCode === 'invalidEmail') return appT.invalidEmail;
    if (loginFeedbackCode === 'invalidPassword') return appT.invalidPassword;
    return '';
  };

  const resolveFormStatus = () => {
    if (formStatusCode === 'errName') return appT.errName;
    if (formStatusCode === 'errTerms') return appT.errTerms;
    if (formStatusCode === 'fabQuick') return appT.fabQuick;
    if (formStatusCode === 'submitted') {
      return appT.formSubmitted(submittedSnapshot.name, submittedSnapshot.category);
    }
    return '';
  };

  const resolveTaskTitle = (task: Task) => {
    if (task.titleKey) {
      return appT[task.titleKey];
    }
    return task.title;
  };

  const handleLoginSubmit = (e?: React.FormEvent) => {
    if (e) e.preventDefault();
    if (!loginEmail.includes('@')) {
      setLoginFeedbackCode('invalidEmail');
      return;
    }
    if (loginPassword.length < 6) {
      setLoginFeedbackCode('invalidPassword');
      return;
    }

    setIsAuthenticating(true);
    setLoginFeedbackCode('');
    setTimeout(() => {
      setIsAuthenticating(false);
      setCurrentRoute('dashboard');
    }, 400);
  };

  const handleLogout = () => {
    setDrawerOpen(false);
    setCurrentRoute('login');
    setLoginFeedbackCode('');
  };

  const handleAddTask = () => {
    if (!newTaskInput.trim()) return;
    const newTask: Task = {
      id: String(Date.now()),
      title: newTaskInput.trim(),
      done: false,
    };
    setTasks((prev) => [newTask, ...prev]);
    setNewTaskInput('');
  };

  const handleToggleTask = (id: string) => {
    setTasks((prev) =>
      prev.map((t) => (t.id === id ? { ...t, done: !t.done } : t))
    );
  };

  const handleDeleteTask = (id: string) => {
    setTasks((prev) => prev.filter((t) => t.id !== id));
  };

  const handleClearTasks = () => {
    setTasks([]);
  };

  const handleFormSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!formName.trim()) {
      setFormStatusCode('errName');
      return;
    }
    if (!formTerms) {
      setFormStatusCode('errTerms');
      return;
    }
    setSubmittedSnapshot({ name: formName, category: formCategory });
    setFormStatusCode('submitted');
  };

  const codeSnippets: Record<string, { label: string; file: string; code: string }> = {
    routes: {
      label: 'routes.xml',
      file: 'examples/enterprise-dashboard/src/main/res/kairo/routes.xml',
      code: `<Routes initial="login">
    <Route name="login" view="login.xml" history="false" transition="fade"/>
    <Route name="main" view="main.xml" initialRoute="dashboard" transition="fade">
        <Route name="dashboard" view="fragments/dashboard.xml" slot="content" transition="fade"/>
        <Route name="tasks" view="fragments/tasks.xml" slot="content" transition="slide"/>
        <Route name="form" view="fragments/form.xml" slot="content" transition="slide"/>
        <Route name="profile" view="fragments/profile.xml" slot="content" transition="slide"/>
    </Route>
</Routes>`,
    },
    shell: {
      label: 'main.xml (Shell)',
      file: 'examples/login-slice/src/main/res/kairo/main.xml',
      code: `<Screen id="mainScreen" target="dev.kairo.examples.login.MainScreen" class="shell-page">
  <Stack id="shellStack" class="shell-stack">
    <Column id="shellFrame" class="shell-frame">
      <TopBar id="appTopBar" class="topbar">
        <TopBarLeading class="topbar-leading">
          <TopBarAction id="btnToggleDrawer" class="topbar-icon-btn" text="{drawerToggleText}" onClick="toggleDrawer"/>
          <TopBarLogo class="topbar-logo" src="images/kairo_emblem.png"/>
        </TopBarLeading>
        <TopBarCenter class="topbar-center">
          <TopBarTitle id="shellTopTitle" text="{currentTitle}" subtitle="{currentSubtitle}"/>
        </TopBarCenter>
        <TopBarTrailing class="topbar-trailing">
          <TopBarAction id="btnLang" class="topbar-pill-btn" text="{languageCodeLabel}" onClick="toggleLanguage"/>
          <TopBarAction id="btnNotifications" class="topbar-pill-btn" text="{notificationsLabel}" onClick="openNotifications"/>
          <TopBarAction id="btnTopProfile" class="topbar-avatar-btn" text="AD" onClick="openProfile"/>
        </TopBarTrailing>
      </TopBar>

      <Slot id="mainSlot" name="content" class="main-slot"/>

      <NavBar id="appNavBar" class="navbar">
        <NavItem id="navDash" class="nav-tab" route="dashboard" text="{t('nav.home')}" selected="{currentRoute == 'dashboard'}"/>
        <NavItem id="navTasks" class="nav-tab" route="tasks" text="{t('nav.tasks')}" selected="{currentRoute == 'tasks'}"/>
        <NavItem id="navForm" class="nav-tab" route="form" text="{t('nav.form')}" selected="{currentRoute == 'form'}"/>
        <NavItem id="navProfile" class="nav-tab" route="profile" text="{t('nav.profile')}" selected="{currentRoute == 'profile'}"/>
      </NavBar>
    </Column>

    <Box id="drawerBackdrop" class="drawer-backdrop" if="{drawerOpen}" onClick="closeDrawer"/>
    <Drawer id="appDrawer" class="drawer" if="{drawerOpen}" open="{drawerOpen}">
      <DrawerSection class="drawer-section" title="{t('drawer.modules')}">
        <DrawerItem route="dashboard" class="drawer-item" text="{t('drawer.dashboard')}" onClick="openRouteFromDrawer('dashboard')"/>
        <DrawerItem route="tasks" class="drawer-item" text="{t('drawer.tasks')}" onClick="openRouteFromDrawer('tasks')"/>
        <DrawerItem route="form" class="drawer-item" text="{t('drawer.form')}" onClick="openRouteFromDrawer('form')"/>
        <DrawerItem route="profile" class="drawer-item" text="{t('drawer.profile')}" onClick="openRouteFromDrawer('profile')"/>
      </DrawerSection>
      <DrawerFooter class="drawer-footer"><DrawerItem class="drawer-logout-btn" text="{t('common.logout')}" onClick="logout"/></DrawerFooter>
    </Drawer>

    <FloatActionButton id="shellFab" class="shell-fab" text="+" onClick="onFabClick" position="bottom-end"/>
  </Stack>
</Screen>`,
    },
    dashboard: {
      label: 'fragments/dashboard.xml',
      file: 'examples/login-slice/src/main/res/kairo/fragments/dashboard.xml',
      code: `<Fragment id="dashboardFragment" target="dev.kairo.examples.login.DashboardFragment" class="fragment-page">
  <Scroll class="fragment-scroll">
    <Column class="fragment-body">
      <Card id="dashBannerCard" class="banner-card" elevation="1">
        <Text class="banner-heading" value="{t('dash.bannerHeading')}"/>
        <Text id="dashBannerText" class="banner-body" value="{bannerText}"/>
        <Button id="btnDashPing" class="btn-subtle-indigo" onClick="triggerPing">{pingButtonText}</Button>
      </Card>
      <Row class="stats-row">
        <Card id="cardStats1" class="stat-card" elevation="1">
          <Text class="stat-label" value="{t('dash.totalWidgets')}"/>
          <Text id="widgetCountText" class="stat-value" value="{widgetSummary}"/>
          <Progress class="progress-emerald" value="1.0" max="1.0" indeterminate="false"/>
        </Card>
        <Card id="cardStats2" class="stat-card" elevation="1">
          <Text class="stat-label" value="{t('dash.platform')}"/>
          <Text class="stat-value-indigo" value="{t('dash.platformValue')}"/>
          <Progress class="progress-indigo" value="0.95" max="1.0" indeterminate="false"/>
        </Card>
      </Row>
      <Row class="quick-row">
        <Card id="quickTasksCard" class="quick-card" elevation="1" onClick="goToTasks">
          <Text class="quick-title-indigo" value="{t('dash.viewTasks')}"/>
          <Text class="quick-sub" value="{t('dash.viewTasksSub')}"/>
        </Card>
        <Card id="quickFormCard" class="quick-card" elevation="1" onClick="goToForm">
          <Text class="quick-title-purple" value="{t('dash.formTitle')}"/>
          <Text class="quick-sub" value="{t('dash.formSub')}"/>
        </Card>
      </Row>
    </Column>
  </Scroll>
</Fragment>`,
    },
    tasks: {
      label: 'fragments/tasks.xml',
      file: 'examples/login-slice/src/main/res/kairo/fragments/tasks.xml',
      code: `<Fragment id="tasksFragment" target="dev.kairo.examples.login.TasksFragment" class="fragment-page">
  <Scroll class="fragment-scroll">
    <Column class="fragment-body">
      <Row class="tasks-input-row" align="center">
        <Input id="taskInput" class="field task-field" placeholder="{t('tasks.inputPlaceholder')}"
               value="{taskInputText}" onChange="onTaskInputChanged"/>
        <Button id="btnAddTask" class="btn-add-task" onClick="addTask">{t('tasks.add')}</Button>
      </Row>
      <Row class="tasks-meta-row" align="center">
        <Text id="taskStatus" class="tasks-count-label" value="{statusText}"/>
        <Button id="clearTasksBtn" class="btn-danger-ghost" onClick="clearAll">{t('tasks.clearAll')}</Button>
      </Row>
      <List id="tasksList" class="tasks-list" items="{tasks}" key="id" emptyMessage="{t('tasks.empty')}">
        <Item for="{tasks}" key="{item.id}">
          <Card class="task-card" elevation="1">
            <Row class="task-row" align="center">
              <Checkbox checked="{item.done}" onChange="toggleTask(item.id)"/>
              <Text class="task-title" value="{item.title}"/>
              <Button class="btn-task-delete" onClick="deleteTask(item.id)">{t('tasks.delete')}</Button>
            </Row>
          </Card>
        </Item>
      </List>
    </Column>
  </Scroll>
</Fragment>`,
    },
    form: {
      label: 'fragments/form.xml',
      file: 'examples/login-slice/src/main/res/kairo/fragments/form.xml',
      code: `<Fragment id="formFragment" target="dev.kairo.examples.login.AppFormFragment" class="fragment-page">
  <Scroll class="fragment-scroll">
    <Column class="fragment-body">
      <Card class="form-card" elevation="1">
        <Form id="registerForm" class="form-container" validateOn="submit">
          <FormField name="fullName" label="{t('form.fullName')}">
            <Column class="field-group">
              <Text class="field-label" value="{t('form.fullName')}"/>
              <Input id="formName" class="field" value="{fullName}" onChange="onNameChanged"/>
            </Column>
          </FormField>
          <FormField name="category" label="{t('form.category')}">
            <Column class="field-group">
              <Text class="field-label" value="{t('form.category')}"/>
              <Select id="formCategory" options="Arquitetura,Backend,Frontend,Mobile"
                      value="{category}" onChange="onCategoryChanged"/>
            </Column>
          </FormField>
          <FormField name="bio" label="{t('form.bio')}">
            <Column class="field-group">
              <Text class="field-label" value="{t('form.bio')}"/>
              <TextArea id="formBio" class="field-textarea" rows="3" value="{bio}" onChange="onBioChanged"/>
            </Column>
          </FormField>
          <Button id="btnSubmitForm" class="primary-btn" onClick="submitForm">{t('form.submit')}</Button>
        </Form>
      </Card>
    </Column>
  </Scroll>
</Fragment>`,
    },
    profile: {
      label: 'fragments/profile.xml',
      file: 'examples/login-slice/src/main/res/kairo/fragments/profile.xml',
      code: `<Fragment id="profileFragment" target="dev.kairo.examples.login.ProfileFragment" class="fragment-page">
  <Scroll class="fragment-scroll">
    <Column class="fragment-body">
      <Card class="profile-card" elevation="1">
        <Row class="profile-header" align="center">
          <Box class="avatar-circle-lg"><Text class="avatar-initials-lg" value="AD"/></Box>
          <Column class="profile-info-col" gap="3">
            <Text id="profUserName" class="profile-name" value="{userName}"/>
            <Text id="profUserRole" class="subtitle" value="{userRole}"/>
            <Row align="center"><DrawerBadge class="badge-verified" value="{t('profile.verified')}"/></Row>
          </Column>
        </Row>
        <Divider orientation="horizontal"/>
        <Switch id="profTelemetry" label="{t('profile.telemetry')}" checked="{telemetryEnabled}" onChange="onTelemetryChanged"/>
        <Column class="field-group">
          <Text class="field-label" value="{t('profile.languageLabel')}"/>
          <Select id="profLang" options="Português,English" value="{selectedLanguage}" onChange="onLanguageChanged"/>
        </Column>
        <Button id="btnLogout" class="btn-danger-outline" onClick="logout">{t('common.logout')}</Button>
      </Card>
    </Column>
  </Scroll>
</Fragment>`,
    },
    css: {
      label: 'login.css',
      file: 'examples/login-slice/src/main/res/kairo/login.css',
      code: `Screen.shell-page { background: token(color.surface); }
Stack.shell-stack { width: fill; height: fill; align: stretch; }
Row.topbar { width: fill; background: token(color.chromeBg); padding: token(topbar.padV) token(spacing.md); }
Row.navbar { width: fill; background: token(color.chromeBg); padding: token(navbar.padV) token(spacing.xs); }
Button.nav-tab { grow: 1; width: fill; background: transparent; color: token(color.subtle); }
Button.nav-tab:selected { background: token(color.primarySoft); color: token(color.primaryText); }
Column.drawer { width: token(drawer.width); height: fill; align: start; background: token(color.cardBg); }
Button.shell-fab { align: end; width: token(fab.size); height: token(fab.size); border-radius: 9999px; }`,
    },
    activity: {
      label: 'KairoMainActivity.java',
      file: 'kairo/libraries/kairo-platform-android/src/main/java/dev/kairo/platform/android/KairoMainActivity.java',
      code: `public class KairoMainActivity extends Activity {
  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    ComponentRegistry registry = new ComponentRegistry();
    BasicComponents.registerAll(registry);
    InputComponents.registerAll(registry);
    FormController.registerAll(registry);
    KairoListDiff.registerAll(registry);
    Router.registerAll(registry);
    NavigationComponents.registerAll(registry);

    mountedHost = new AndroidPlatformHost().bootstrap(this, registry);
    String routesXml = resolveFirstAvailableText(resources, routesAssetCandidates());
    CssStylesheet css = new KairoCssParser().parse(resolveFirstAvailableText(resources, stylesheetAssetCandidates()));
    mountedHost.runtime().mountRoutes(routesXml, css, viewport);
  }
}`,
    },
  };

  const feedbackText = resolveLoginFeedback();
  const formStatusText = resolveFormStatus();

  return (
    <section className="py-16 lg:py-24 border-b border-zinc-200 dark:border-zinc-800">
      <div className="max-w-[1280px] mx-auto px-4 sm:px-6 lg:px-8">
        {/* Header */}
        <div className="max-w-3xl mb-12">
          <div className="inline-flex items-center gap-2 px-3 py-1 rounded-full text-xs font-semibold bg-indigo-50 dark:bg-indigo-950/60 text-[#4F46E5] dark:text-indigo-400 border border-indigo-200 dark:border-indigo-800/60 mb-4">
            <Smartphone className="w-3.5 h-3.5" />
            <span>{appT.sectionBadge}</span>
          </div>
          <h2 className="text-3xl sm:text-4xl font-bold tracking-tight text-zinc-900 dark:text-zinc-50 text-balance">
            {appT.sectionHeading}
          </h2>
          <p className="mt-3 text-base sm:text-lg text-zinc-600 dark:text-zinc-400 leading-relaxed text-balance">
            {appT.sectionDescPrefix} (<code className="text-sm font-mono text-zinc-900 dark:text-zinc-200">&lt;Routes&gt;</code>),{' '}
            {appT.sectionDescMid1} (<code className="text-sm font-mono text-zinc-900 dark:text-zinc-200">&lt;TopBar&gt;</code>,{' '}
            <code className="text-sm font-mono text-zinc-900 dark:text-zinc-200">&lt;NavBar&gt;</code>,{' '}
            <code className="text-sm font-mono text-zinc-900 dark:text-zinc-200">&lt;Drawer&gt;</code>),{' '}
            {appT.sectionDescMid2} (<code className="text-sm font-mono text-zinc-900 dark:text-zinc-200">&lt;FloatActionButton&gt;</code>),{' '}
            {appT.sectionDescSuffix} <code className="text-sm font-mono text-zinc-900 dark:text-zinc-200">StableKey</code>.
          </p>
        </div>

        {/* Dual Layout: Live Interactive App + Declarative Code Inspector */}
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-8 items-start">
          {/* Column 1: Interactive Device Shell */}
          <div className="lg:col-span-5 flex flex-col items-center">
            <div className="w-full max-w-[380px] rounded-[36px] p-3 shadow-2xl bg-zinc-900 border-4 border-zinc-800 ring-1 ring-zinc-700/50">
              {/* Notch / Speaker bar */}
              <div className="flex items-center justify-between px-6 pt-1 pb-2">
                <span className="text-[11px] font-semibold text-zinc-400">9:41</span>
                <div className="w-20 h-4 bg-zinc-950 rounded-full flex items-center justify-center">
                  <div className="w-2 h-2 rounded-full bg-zinc-800" />
                </div>
                <div className="flex items-center gap-1.5 text-zinc-400">
                  <span className="text-[10px] font-semibold">5G</span>
                  <div className="w-4 h-2 rounded-sm border border-zinc-500 bg-emerald-500" />
                </div>
              </div>

              {/* Screen Body */}
              <div className="relative w-full h-[620px] rounded-[26px] overflow-hidden bg-[#09090B] text-zinc-100 flex flex-col select-none">
                {/* 1. LOGIN SCREEN */}
                {currentRoute === 'login' && (
                  <div className="flex-1 flex flex-col p-5 overflow-y-auto justify-between">
                    <div className="space-y-4 pt-4">
                      {/* Logo & Header */}
                      <div className="flex items-center justify-between">
                        <div className="flex items-center gap-3">
                          <div className="w-10 h-10 rounded-xl bg-indigo-600/20 border border-indigo-500/30 flex items-center justify-center">
                            <KairoMark className="w-6 h-6 text-indigo-400" />
                          </div>
                          <div>
                            <h3 className="text-xl font-bold text-zinc-100">{appT.suiteTitle}</h3>
                            <p className="text-xs text-zinc-400">{appT.suiteSub}</p>
                          </div>
                        </div>
                        <button
                          type="button"
                          onClick={() => setAppLang((prev) => (prev === 'pt' ? 'en' : 'pt'))}
                          className="px-2.5 py-1 rounded-lg bg-zinc-800 hover:bg-zinc-700 text-xs font-bold text-indigo-300 transition-colors cursor-pointer"
                        >
                          🌐 {appLang.toUpperCase()}
                        </button>
                      </div>

                      <div className="h-px bg-zinc-800 my-2" />

                      {/* Card Content */}
                      <div className="bg-[#121217] border border-zinc-800/80 rounded-2xl p-4 space-y-3.5">
                        <div className="space-y-1">
                          <label className="text-xs font-medium text-zinc-300">{appT.emailLabel}</label>
                          <input
                            type="email"
                            value={loginEmail}
                            onChange={(e) => setLoginEmail(e.target.value)}
                            placeholder={appT.emailPlaceholder}
                            className="w-full h-10 px-3 rounded-lg bg-[#18181F] border border-zinc-700/80 text-xs text-zinc-100 focus:outline-none focus:border-indigo-500"
                          />
                        </div>

                        <div className="space-y-1">
                          <label className="text-xs font-medium text-zinc-300">{appT.passLabel}</label>
                          <input
                            type="password"
                            value={loginPassword}
                            onChange={(e) => setLoginPassword(e.target.value)}
                            placeholder="••••••••"
                            className="w-full h-10 px-3 rounded-lg bg-[#18181F] border border-zinc-700/80 text-xs text-zinc-100 focus:outline-none focus:border-indigo-500"
                          />
                        </div>

                        {/* Checkbox and Switch */}
                        <div className="flex items-center justify-between pt-1 text-xs">
                          <label className="flex items-center gap-2 cursor-pointer text-zinc-300">
                            <input
                              type="checkbox"
                              checked={rememberMe}
                              onChange={(e) => setRememberMe(e.target.checked)}
                              className="w-4 h-4 rounded text-indigo-600 accent-indigo-600"
                            />
                            <span>{appT.remember}</span>
                          </label>

                          <button
                            type="button"
                            onClick={() => setAppDarkMode(!appDarkMode)}
                            className="flex items-center gap-1.5 text-zinc-400 hover:text-zinc-200 cursor-pointer"
                          >
                            {appDarkMode ? <Moon className="w-3.5 h-3.5 text-indigo-400" /> : <Sun className="w-3.5 h-3.5 text-amber-400" />}
                            <span>{appDarkMode ? appT.darkLabel : appT.lightLabel}</span>
                          </button>
                        </div>

                        {/* Select environment */}
                        <div className="space-y-1 pt-1">
                          <label className="text-[11px] font-medium text-zinc-400">{appT.envLabel}</label>
                          <select
                            value={loginEnv}
                            onChange={(e) => setLoginEnv(e.target.value as 'prod' | 'staging' | 'local')}
                            className="w-full h-9 px-2.5 rounded-lg bg-[#18181F] border border-zinc-700/80 text-xs text-zinc-200 focus:outline-none"
                          >
                            <option value="prod">{appT.envProd}</option>
                            <option value="staging">{appT.envStaging}</option>
                            <option value="local">{appT.envLocal}</option>
                          </select>
                        </div>

                        {/* Progress */}
                        <div className="space-y-1 pt-1">
                          <div className="flex justify-between text-[10px] text-zinc-400">
                            <span>{appT.syncLabel}</span>
                            <span>100%</span>
                          </div>
                          <div className="w-full h-1.5 bg-zinc-800 rounded-full overflow-hidden">
                            <div className="h-full bg-indigo-500 rounded-full w-full" />
                          </div>
                        </div>

                        {feedbackText && (
                          <p className="text-xs text-rose-400 font-medium">{feedbackText}</p>
                        )}

                        <button
                          type="button"
                          onClick={() => handleLoginSubmit()}
                          disabled={isAuthenticating}
                          className="w-full h-10 mt-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 active:bg-indigo-700 text-white font-medium text-xs flex items-center justify-center gap-2 transition-colors cursor-pointer"
                        >
                          {isAuthenticating ? (
                            <span>{appT.loggingIn}</span>
                          ) : (
                            <>
                              <span>{appT.loginBtn}</span>
                              <ChevronRight className="w-4 h-4" />
                            </>
                          )}
                        </button>
                      </div>
                    </div>

                    <div className="text-center py-2 text-[10px] text-zinc-500">
                      {appT.frameworkFooter}
                    </div>
                  </div>
                )}

                {/* 2. AUTHENTICATED MULTI-SCREEN SHELL */}
                {currentRoute !== 'login' && (
                  <div className="flex-1 flex flex-col relative overflow-hidden">
                    {/* TOPBAR */}
                    <header className="h-14 px-3.5 border-b border-zinc-800 bg-[#101014] flex items-center justify-between shrink-0 z-20">
                      <div className="flex items-center gap-2.5">
                        <button
                          type="button"
                          onClick={() => setDrawerOpen(true)}
                          className="p-1.5 rounded-md hover:bg-zinc-800 text-zinc-400 hover:text-zinc-100 cursor-pointer"
                          aria-label={appT.openDrawerAria}
                        >
                          <Menu className="w-4 h-4" />
                        </button>
                        {currentRoute !== 'dashboard' && (
                          <button
                            type="button"
                            onClick={() => setCurrentRoute('dashboard')}
                            className="p-1 rounded-md hover:bg-zinc-800 text-zinc-400 hover:text-zinc-100 cursor-pointer"
                            aria-label={appT.backAria}
                          >
                            <ArrowLeft className="w-4 h-4" />
                          </button>
                        )}
                        <div>
                          <h4 className="text-xs font-semibold text-zinc-100 leading-tight">
                            {currentRoute === 'dashboard' && appT.dashTitle}
                            {currentRoute === 'tasks' && appT.tasksTitle}
                            {currentRoute === 'form' && appT.formTitle}
                            {currentRoute === 'profile' && appT.profileTitle}
                          </h4>
                          <p className="text-[10px] text-zinc-400 leading-none">
                            {currentRoute === 'dashboard' && appT.dashSub}
                            {currentRoute === 'tasks' && appT.tasksSub(tasks.length)}
                            {currentRoute === 'form' && appT.formSub}
                            {currentRoute === 'profile' && appT.profileSub}
                          </p>
                        </div>
                      </div>

                      <div className="flex items-center gap-1.5">
                        <button
                          type="button"
                          onClick={() => setAppLang((prev) => (prev === 'pt' ? 'en' : 'pt'))}
                          className="px-2 py-1 rounded-md bg-zinc-800/90 hover:bg-zinc-700 text-[10px] font-bold text-indigo-300 transition-colors cursor-pointer"
                          title="PT / EN"
                        >
                          🌐 {appLang.toUpperCase()}
                        </button>
                        <button
                          type="button"
                          onClick={() => setNotifCount(0)}
                          className="relative p-1.5 rounded-md hover:bg-zinc-800 text-zinc-400 hover:text-zinc-100 cursor-pointer"
                        >
                          <Bell className="w-4 h-4" />
                          {notifCount > 0 && (
                            <span className="absolute top-1 right-1 w-2 h-2 rounded-full bg-indigo-500" />
                          )}
                        </button>
                        <button
                          type="button"
                          onClick={() => setCurrentRoute('profile')}
                          className="w-7 h-7 rounded-full bg-indigo-600/30 border border-indigo-500/40 flex items-center justify-center text-[10px] font-bold text-indigo-300 cursor-pointer"
                        >
                          AD
                        </button>
                      </div>
                    </header>

                    {/* DRAWER OVERLAY */}
                    {drawerOpen && (
                      <div className="absolute inset-0 z-30 flex">
                        <div
                          className="absolute inset-0 bg-black/60 backdrop-blur-xs transition-opacity"
                          onClick={() => setDrawerOpen(false)}
                        />
                        <div className="relative w-64 h-full bg-[#121217] border-r border-zinc-800 p-4 flex flex-col justify-between shadow-2xl">
                          <div>
                            {/* Drawer Header */}
                            <div className="flex items-center justify-between pb-4 border-b border-zinc-800">
                              <div className="flex items-center gap-2.5">
                                <div className="w-9 h-9 rounded-full bg-indigo-600 flex items-center justify-center text-xs font-bold text-white">
                                  AD
                                </div>
                                <div>
                                  <div className="text-xs font-semibold text-zinc-100 flex items-center gap-1.5">
                                    <span>Abílio Master</span>
                                    <span className="px-1.5 py-0.5 rounded text-[9px] font-bold bg-indigo-500/20 text-indigo-400">PRO</span>
                                  </div>
                                  <p className="text-[10px] text-zinc-400">abilio@kairo.dev</p>
                                </div>
                              </div>
                              <button
                                type="button"
                                onClick={() => setDrawerOpen(false)}
                                className="p-1 text-zinc-400 hover:text-zinc-100 cursor-pointer"
                              >
                                <X className="w-4 h-4" />
                              </button>
                            </div>

                            {/* Drawer Navigation Items */}
                            <div className="py-4 space-y-1">
                              <p className="px-2 text-[10px] font-medium text-zinc-500 uppercase tracking-wider mb-2">{appT.modulesHeader}</p>
                              {[
                                { id: 'dashboard', label: appT.dashTitle, icon: Home },
                                { id: 'tasks', label: appT.drawerTasks, icon: ListTodo },
                                { id: 'form', label: appT.formTitle, icon: FileText },
                                { id: 'profile', label: appT.drawerProfile, icon: User },
                              ].map((item) => {
                                const Icon = item.icon;
                                const active = currentRoute === item.id;
                                return (
                                  <button
                                    key={item.id}
                                    type="button"
                                    onClick={() => {
                                      setCurrentRoute(item.id as RouteName);
                                      setDrawerOpen(false);
                                    }}
                                    className={`w-full flex items-center gap-3 px-3 py-2 rounded-lg text-xs font-medium transition-colors cursor-pointer ${
                                      active
                                        ? 'bg-indigo-600/20 text-indigo-300 border border-indigo-500/30'
                                        : 'text-zinc-400 hover:bg-zinc-800 hover:text-zinc-100'
                                    }`}
                                  >
                                    <Icon className="w-4 h-4" />
                                    <span>{item.label}</span>
                                  </button>
                                );
                              })}
                            </div>
                          </div>

                          {/* Drawer Footer */}
                          <div className="pt-4 border-t border-zinc-800">
                            <button
                              type="button"
                              onClick={handleLogout}
                              className="w-full flex items-center gap-2.5 px-3 py-2 rounded-lg text-xs text-rose-400 hover:bg-rose-950/30 transition-colors cursor-pointer"
                            >
                              <LogOut className="w-4 h-4" />
                              <span>{appT.logout}</span>
                            </button>
                          </div>
                        </div>
                      </div>
                    )}

                    {/* CONTENT SLOT */}
                    <div className="flex-1 overflow-y-auto p-4 space-y-4 pb-20">
                      {/* SCREEN: DASHBOARD */}
                      {currentRoute === 'dashboard' && (
                        <div className="space-y-4">
                          {/* Banner Box */}
                          <div className="p-3.5 rounded-2xl bg-gradient-to-r from-indigo-950/60 to-purple-950/60 border border-indigo-800/40">
                            <div className="flex items-center gap-2 text-indigo-400 text-xs font-semibold mb-1">
                              <ShieldCheck className="w-4 h-4" />
                              <span>{appT.activeGraph}</span>
                            </div>
                            <p className="text-xs text-zinc-300">
                              {appT.activeGraphDesc}
                            </p>
                          </div>

                          {/* Metric Cards */}
                          <div className="grid grid-cols-2 gap-3">
                            <div className="bg-[#121217] border border-zinc-800 rounded-2xl p-3.5 space-y-1.5">
                              <span className="text-[11px] text-zinc-400">{appT.totalWidgets}</span>
                              <div className="text-lg font-bold text-zinc-100">{appT.activeWidgets}</div>
                              <div className="w-full h-1 bg-zinc-800 rounded-full overflow-hidden">
                                <div className="h-full bg-emerald-500 w-full" />
                              </div>
                            </div>
                            <div className="bg-[#121217] border border-zinc-800 rounded-2xl p-3.5 space-y-1.5">
                              <span className="text-[11px] text-zinc-400">{appT.pendingTasks}</span>
                              <div className="text-lg font-bold text-indigo-400">
                                {tasks.filter((t) => !t.done).length} {appT.ofLabel} {tasks.length}
                              </div>
                              <div className="w-full h-1 bg-zinc-800 rounded-full overflow-hidden">
                                <div className="h-full bg-indigo-500" style={{ width: `${(tasks.filter((t) => t.done).length / (tasks.length || 1)) * 100}%` }} />
                              </div>
                            </div>
                          </div>

                          {/* Quick Actions */}
                          <div className="space-y-2">
                            <h5 className="text-xs font-semibold text-zinc-300">{appT.quickActions}</h5>
                            <div className="grid grid-cols-2 gap-2.5">
                              <button
                                type="button"
                                onClick={() => setCurrentRoute('tasks')}
                                className="p-3 rounded-xl bg-[#121217] border border-zinc-800 hover:border-zinc-700 text-left transition-colors cursor-pointer"
                              >
                                <ListTodo className="w-4 h-4 text-indigo-400 mb-1" />
                                <div className="text-xs font-medium text-zinc-200">{appT.viewTasks}</div>
                                <div className="text-[10px] text-zinc-500">{appT.listDiffSub}</div>
                              </button>
                              <button
                                type="button"
                                onClick={() => setCurrentRoute('form')}
                                className="p-3 rounded-xl bg-[#121217] border border-zinc-800 hover:border-zinc-700 text-left transition-colors cursor-pointer"
                              >
                                <FileText className="w-4 h-4 text-purple-400 mb-1" />
                                <div className="text-xs font-medium text-zinc-200">{appT.formAction}</div>
                                <div className="text-[10px] text-zinc-500">{appT.validatedFieldsSub}</div>
                              </button>
                            </div>
                          </div>

                          {/* Progress section */}
                          <div className="bg-[#121217] border border-zinc-800 rounded-2xl p-3.5 space-y-2">
                            <div className="flex items-center justify-between text-xs font-medium">
                              <span className="text-zinc-300">{appT.compliance}</span>
                              <span className="text-emerald-400 font-semibold">{appT.neutral100}</span>
                            </div>
                            <p className="text-[11px] text-zinc-400">
                              {appT.complianceDescPre} <code className="text-[10px] font-mono text-zinc-300">android.*</code> {appT.complianceDescPost}
                            </p>
                          </div>
                        </div>
                      )}

                      {/* SCREEN: TASKS (List diff) */}
                      {currentRoute === 'tasks' && (
                        <div className="space-y-3.5">
                          {/* Input row */}
                          <div className="flex gap-2">
                            <input
                              type="text"
                              value={newTaskInput}
                              onChange={(e) => setNewTaskInput(e.target.value)}
                              onKeyDown={(e) => e.key === 'Enter' && handleAddTask()}
                              placeholder={appT.newTaskPlaceholder}
                              className="flex-1 h-9 px-3 rounded-lg bg-[#18181F] border border-zinc-700 text-xs text-zinc-100 focus:outline-none focus:border-indigo-500"
                            />
                            <button
                              type="button"
                              onClick={handleAddTask}
                              className="px-3 h-9 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-medium flex items-center gap-1 cursor-pointer"
                            >
                              <Plus className="w-3.5 h-3.5" />
                              <span>{appT.addBtn}</span>
                            </button>
                          </div>

                          {/* List of items */}
                          <div className="space-y-2">
                            <div className="flex items-center justify-between text-[11px] text-zinc-400">
                              <span>{appT.itemsLabel} ({tasks.length})</span>
                              {tasks.length > 0 && (
                                <button
                                  type="button"
                                  onClick={handleClearTasks}
                                  className="text-rose-400 hover:text-rose-300 cursor-pointer"
                                >
                                  {appT.clearAll}
                                </button>
                              )}
                            </div>

                            {tasks.length === 0 ? (
                              <div className="py-8 text-center text-xs text-zinc-500 bg-[#121217] rounded-xl border border-dashed border-zinc-800">
                                {appT.noTasks}
                              </div>
                            ) : (
                              tasks.map((task) => (
                                <div
                                  key={task.id}
                                  className="flex items-center justify-between p-3 rounded-xl bg-[#121217] border border-zinc-800/80 hover:border-zinc-700 transition-colors"
                                >
                                  <label className="flex items-center gap-2.5 flex-1 cursor-pointer mr-2">
                                    <input
                                      type="checkbox"
                                      checked={task.done}
                                      onChange={() => handleToggleTask(task.id)}
                                      className="w-4 h-4 rounded text-indigo-600 accent-indigo-600 cursor-pointer"
                                    />
                                    <span className={`text-xs ${task.done ? 'line-through text-zinc-500' : 'text-zinc-200'}`}>
                                      {resolveTaskTitle(task)}
                                    </span>
                                  </label>
                                  <button
                                    type="button"
                                    onClick={() => handleDeleteTask(task.id)}
                                    className="text-zinc-500 hover:text-rose-400 p-1 cursor-pointer"
                                    aria-label={appT.deleteTaskAria}
                                  >
                                    <Trash2 className="w-3.5 h-3.5" />
                                  </button>
                                </div>
                              ))
                            )}
                          </div>
                        </div>
                      )}

                      {/* SCREEN: FORM & VALIDATION */}
                      {currentRoute === 'form' && (
                        <form onSubmit={handleFormSubmit} className="space-y-3.5">
                          <div className="bg-[#121217] border border-zinc-800 rounded-2xl p-4 space-y-3">
                            <div className="space-y-1">
                              <label className="text-[11px] font-medium text-zinc-300">{appT.fullName}</label>
                              <input
                                type="text"
                                value={formName}
                                onChange={(e) => setFormName(e.target.value)}
                                className="w-full h-9 px-3 rounded-lg bg-[#18181F] border border-zinc-700 text-xs text-zinc-100 focus:outline-none focus:border-indigo-500"
                              />
                            </div>

                            <div className="space-y-1">
                              <label className="text-[11px] font-medium text-zinc-300">{appT.contactEmail}</label>
                              <input
                                type="email"
                                value={formEmail}
                                onChange={(e) => setFormEmail(e.target.value)}
                                className="w-full h-9 px-3 rounded-lg bg-[#18181F] border border-zinc-700 text-xs text-zinc-100 focus:outline-none focus:border-indigo-500"
                              />
                            </div>

                            <div className="space-y-1">
                              <label className="text-[11px] font-medium text-zinc-300">{appT.specArea}</label>
                              <select
                                value={formCategory}
                                onChange={(e) => setFormCategory(e.target.value)}
                                className="w-full h-9 px-2.5 rounded-lg bg-[#18181F] border border-zinc-700 text-xs text-zinc-200 focus:outline-none"
                              >
                                <option value="Arquitetura">{appT.catArch}</option>
                                <option value="Backend">{appT.catBackend}</option>
                                <option value="Frontend">{appT.catFrontend}</option>
                                <option value="Mobile">{appT.catMobile}</option>
                              </select>
                            </div>

                            <div className="space-y-1">
                              <label className="text-[11px] font-medium text-zinc-300">{appT.bioNotes}</label>
                              <textarea
                                rows={3}
                                value={formBio}
                                onChange={(e) => setFormBio(e.target.value)}
                                className="w-full p-2.5 rounded-lg bg-[#18181F] border border-zinc-700 text-xs text-zinc-100 focus:outline-none focus:border-indigo-500"
                              />
                            </div>

                            <div className="pt-1 flex items-center justify-between text-xs">
                              <span className="text-zinc-300">{appT.notificationsAlerts}</span>
                              <button
                                type="button"
                                onClick={() => setFormNotifications(!formNotifications)}
                                className={`w-9 h-5 rounded-full p-0.5 transition-colors cursor-pointer ${
                                  formNotifications ? 'bg-indigo-600' : 'bg-zinc-700'
                                }`}
                              >
                                <div className={`w-4 h-4 rounded-full bg-white transition-transform ${formNotifications ? 'translate-x-4' : 'translate-x-0'}`} />
                              </button>
                            </div>

                            <label className="flex items-center gap-2 pt-1 text-xs text-zinc-300 cursor-pointer">
                              <input
                                type="checkbox"
                                checked={formTerms}
                                onChange={(e) => setFormTerms(e.target.checked)}
                                className="w-4 h-4 rounded text-indigo-600 accent-indigo-600"
                              />
                              <span>{appT.acceptTerms}</span>
                            </label>

                            {formStatusText && (
                              <p className="text-xs text-emerald-400 font-medium pt-1">{formStatusText}</p>
                            )}

                            <button
                              type="submit"
                              className="w-full h-9 mt-2 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold flex items-center justify-center gap-1.5 cursor-pointer"
                            >
                              <Send className="w-3.5 h-3.5" />
                              <span>{appT.submitForm}</span>
                            </button>
                          </div>
                        </form>
                      )}

                      {/* SCREEN: PROFILE & SETTINGS */}
                      {currentRoute === 'profile' && (
                        <div className="space-y-4">
                          <div className="bg-[#121217] border border-zinc-800 rounded-2xl p-4 space-y-3.5">
                            <div className="flex items-center gap-3">
                              <div className="w-12 h-12 rounded-full bg-indigo-600 flex items-center justify-center text-sm font-bold text-white">
                                AD
                              </div>
                              <div>
                                <h4 className="text-sm font-bold text-zinc-100">Abílio DevMaster</h4>
                                <p className="text-xs text-zinc-400">{appT.roleTitle}</p>
                                <div className="mt-1 inline-flex items-center gap-1 px-2 py-0.5 rounded text-[10px] font-bold bg-emerald-500/10 text-emerald-400 border border-emerald-500/20">
                                  <span>{appT.verifiedSession}</span>
                                </div>
                              </div>
                            </div>

                            <div className="h-px bg-zinc-800" />

                            <div className="space-y-3 text-xs">
                              <div className="flex items-center justify-between">
                                <span className="text-zinc-300">{appT.inMemoryDiag}</span>
                                <button
                                  type="button"
                                  onClick={() => setProfileTelemetry(!profileTelemetry)}
                                  className={`w-9 h-5 rounded-full p-0.5 transition-colors cursor-pointer ${
                                    profileTelemetry ? 'bg-indigo-600' : 'bg-zinc-700'
                                  }`}
                                >
                                  <div className={`w-4 h-4 rounded-full bg-white transition-transform ${profileTelemetry ? 'translate-x-4' : 'translate-x-0'}`} />
                                </button>
                              </div>

                              <div className="space-y-1">
                                <label className="text-[11px] font-medium text-zinc-400">{appT.interfaceLang}</label>
                                <select
                                  value={appLang === 'pt' ? 'Português' : 'English'}
                                  onChange={(e) => setAppLang(e.target.value === 'English' ? 'en' : 'pt')}
                                  className="w-full h-8 px-2.5 rounded-lg bg-[#18181F] border border-zinc-700 text-xs text-zinc-200 focus:outline-none"
                                >
                                  <option value="Português">Português</option>
                                  <option value="English">English</option>
                                </select>
                              </div>
                            </div>

                            <div className="pt-2">
                              <button
                                type="button"
                                onClick={handleLogout}
                                className="w-full h-9 rounded-lg border border-rose-500/30 text-rose-400 hover:bg-rose-950/20 text-xs font-semibold flex items-center justify-center gap-2 cursor-pointer transition-colors"
                              >
                                <LogOut className="w-3.5 h-3.5" />
                                <span>{appT.logout}</span>
                              </button>
                            </div>
                          </div>
                        </div>
                      )}
                    </div>

                    {/* FLOAT ACTION BUTTON (FAB) */}
                    <div className="absolute bottom-16 right-4 z-20">
                      <button
                        type="button"
                        onClick={() => {
                          if (currentRoute === 'dashboard') setCurrentRoute('tasks');
                          else if (currentRoute === 'tasks') handleAddTask();
                          else if (currentRoute === 'form') setFormStatusCode('fabQuick');
                          else setCurrentRoute('dashboard');
                        }}
                        className="w-11 h-11 rounded-full bg-indigo-600 hover:bg-indigo-500 active:scale-95 text-white shadow-lg flex items-center justify-center transition-all cursor-pointer ring-2 ring-indigo-400/30"
                        title="FloatActionButton do Kairo"
                      >
                        <Plus className="w-5 h-5" />
                      </button>
                    </div>

                    {/* NAVBAR */}
                    <nav className="h-14 px-2 border-t border-zinc-800 bg-[#101014] flex items-center justify-around shrink-0 z-20">
                      {[
                        { id: 'dashboard', label: appT.homeTab, icon: Home },
                        { id: 'tasks', label: appT.tasksTab, icon: ListTodo },
                        { id: 'form', label: appT.formTab, icon: FileText },
                        { id: 'profile', label: appT.profileTab, icon: User },
                      ].map((tab) => {
                        const Icon = tab.icon;
                        const active = currentRoute === tab.id;
                        return (
                          <button
                            key={tab.id}
                            type="button"
                            onClick={() => setCurrentRoute(tab.id as RouteName)}
                            className={`flex flex-col items-center justify-center gap-0.5 flex-1 h-full cursor-pointer transition-colors ${
                              active ? 'text-indigo-400 font-semibold' : 'text-zinc-500 hover:text-zinc-300'
                            }`}
                          >
                            <Icon className="w-4 h-4" />
                            <span className="text-[10px]">{tab.label}</span>
                          </button>
                        );
                      })}
                    </nav>
                  </div>
                )}
              </div>
            </div>

            <p className="mt-3 text-xs text-zinc-500 dark:text-zinc-400 text-center">
              {appT.deviceHint}
            </p>
          </div>

          {/* Column 2: Code & Architecture Inspector */}
          <div className="lg:col-span-7 space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-2 border-b border-zinc-200 dark:border-zinc-800 pb-3">
              <div className="flex items-center gap-2">
                <Code className="w-4 h-4 text-indigo-500" />
                <h3 className="text-sm font-semibold text-zinc-900 dark:text-zinc-100">
                  {appT.inspectorTitle}
                </h3>
              </div>
              <span className="text-xs font-mono text-zinc-500 dark:text-zinc-400">
                {codeSnippets[activeCodeTab].file}
              </span>
            </div>

            {/* Code Tabs */}
            <div className="flex flex-wrap gap-1.5 p-1 rounded-xl bg-zinc-100 dark:bg-[#121217] border border-zinc-200 dark:border-zinc-800">
              {Object.entries(codeSnippets).map(([key, item]) => (
                <button
                  key={key}
                  type="button"
                  onClick={() => setActiveCodeTab(key as typeof activeCodeTab)}
                  className={`px-3 py-1.5 text-xs font-mono rounded-lg transition-colors cursor-pointer ${
                    activeCodeTab === key
                      ? 'bg-white dark:bg-zinc-800 text-indigo-600 dark:text-indigo-400 font-bold shadow-xs'
                      : 'text-zinc-600 dark:text-zinc-400 hover:text-zinc-900 dark:hover:text-zinc-200'
                  }`}
                >
                  {item.label}
                </button>
              ))}
            </div>

            {/* Code Box */}
            <div className="relative rounded-2xl bg-[#09090B] border border-zinc-800 overflow-hidden shadow-xl">
              <div className="flex items-center justify-between px-4 py-2.5 border-b border-zinc-800/80 bg-zinc-900/60">
                <div className="flex items-center gap-2">
                  <div className="w-2.5 h-2.5 rounded-full bg-red-500/80" />
                  <div className="w-2.5 h-2.5 rounded-full bg-yellow-500/80" />
                  <div className="w-2.5 h-2.5 rounded-full bg-green-500/80" />
                  <span className="ml-2 text-xs font-mono text-zinc-400">{codeSnippets[activeCodeTab].label}</span>
                </div>
                <div className="text-[11px] font-mono text-emerald-400 flex items-center gap-1.5">
                  <CheckCircle2 className="w-3.5 h-3.5" />
                  <span>{appT.validatedBadge}</span>
                </div>
              </div>

              <pre className="p-4 text-xs font-mono text-zinc-200 overflow-x-auto leading-relaxed max-h-[460px]">
                <code>{codeSnippets[activeCodeTab].code}</code>
              </pre>
            </div>

            {/* Summary bullet points */}
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 pt-2">
              <div className="p-3.5 rounded-xl border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-[#121217]">
                <div className="flex items-center gap-2 text-xs font-semibold text-zinc-900 dark:text-zinc-100 mb-1">
                  <Layers className="w-4 h-4 text-indigo-500" />
                  <span>{appT.decoupledNavTitle}</span>
                </div>
                <p className="text-xs text-zinc-600 dark:text-zinc-400">
                  {appT.decoupledNavDesc}
                </p>
              </div>

              <div className="p-3.5 rounded-xl border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-[#121217]">
                <div className="flex items-center gap-2 text-xs font-semibold text-zinc-900 dark:text-zinc-100 mb-1">
                  <Check className="w-4 h-4 text-emerald-500" />
                  <span>{appT.reconcileTitle}</span>
                </div>
                <p className="text-xs text-zinc-600 dark:text-zinc-400">
                  {appT.reconcileDesc}
                </p>
              </div>
            </div>
          </div>
        </div>
      </div>
    </section>
  );
}

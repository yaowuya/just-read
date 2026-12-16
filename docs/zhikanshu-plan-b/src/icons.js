
/*
 * 只看书 · V8 functional icon family
 * 46 compatible IDs + 8 purpose-built IDs = 54 icons.
 * Host SVG: viewBox="0 0 24 24" fill="none" stroke="currentColor"
 * stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round".
 * Markup is geometry only. No external references, fonts, event handlers,
 * brand emblems, background-colored masks or fixed light/dark colors.
 * Optional icon-accent paths inherit the same currentColor at 10% opacity.
 */
window.READING_ICONS = {
  pause: {
    label: '暂停', category: '阅读',
    markup: '<path d="M8.5 5v14M15.5 5v14"/>'
  },
  pin: {
    label: '置顶', category: '管理',
    markup: '<path class="icon-accent" d="M8 3.5h8l-1 6 3.5 3.5h-13L9 9.5Z" fill="currentColor" fill-opacity=".10" stroke="none"/><path d="M8 3.5h8l-1 6 3.5 3.5h-13L9 9.5Z"/><path d="M12 13v7.5"/>'
  },
  book: {
    label: '阅读', category: '阅读',
    markup: '<path d="M12 6c-2.6-1.8-5.5-2.3-8.5-1.2v14.4c3-1.1 5.9-.6 8.5 1.2 2.6-1.8 5.5-2.3 8.5-1.2V4.8C17.5 3.7 14.6 4.2 12 6Z"/><path d="M12 6v14.4"/>'
  },
  search: {
    label: '搜索', category: '操作',
    markup: '<circle cx="10.5" cy="10.5" r="6.5"/><path d="m15.25 15.25 5.25 5.25"/>'
  },
  plus: {
    label: '添加', category: '操作',
    markup: '<path d="M12 4.5v15M4.5 12h15"/>'
  },
  more: {
    label: '更多', category: '操作',
    markup: '<circle cx="5" cy="12" r="1.25" fill="currentColor" stroke="none"/><circle cx="12" cy="12" r="1.25" fill="currentColor" stroke="none"/><circle cx="19" cy="12" r="1.25" fill="currentColor" stroke="none"/>'
  },
  back: {
    label: '返回', category: '导航',
    markup: '<path d="m14.75 4.75-7.25 7.25 7.25 7.25"/>'
  },
  close: {
    label: '关闭', category: '操作',
    markup: '<path d="m6 6 12 12M18 6 6 18"/>'
  },
  chevron: {
    label: '进入', category: '导航',
    markup: '<path d="m9.25 6 6 6-6 6"/>'
  },
  chevronLeft: {
    label: '上一页', category: '导航',
    markup: '<path d="m14.75 6-6 6 6 6"/>'
  },
  chevronRight: {
    label: '下一页', category: '导航',
    markup: '<path d="m9.25 6 6 6-6 6"/>'
  },
  grid: {
    label: '网格视图', category: '管理',
    markup: '<rect x="3.5" y="3.5" width="6.5" height="6.5" rx="1.8"/><rect x="14" y="3.5" width="6.5" height="6.5" rx="1.8"/><rect x="3.5" y="14" width="6.5" height="6.5" rx="1.8"/><rect x="14" y="14" width="6.5" height="6.5" rx="1.8"/>'
  },
  list: {
    label: '列表与目录', category: '导航',
    markup: '<path d="M8.5 5h12M8.5 12h12M8.5 19h12"/><circle cx="3.75" cy="5" r=".9" fill="currentColor" stroke="none"/><circle cx="3.75" cy="12" r=".9" fill="currentColor" stroke="none"/><circle cx="3.75" cy="19" r=".9" fill="currentColor" stroke="none"/>'
  },
  folder: {
    label: '分组', category: '管理',
    markup: '<path d="M3.5 8V6a2 2 0 0 1 2-2h4l2 3h7a2 2 0 0 1 2 2v9.5a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2Z"/>'
  },
  check: {
    label: '完成', category: '状态',
    markup: '<path d="m4.5 12.5 5 5 10-11"/>'
  },
  checkCircle: {
    label: '已完成', category: '状态',
    markup: '<circle cx="12" cy="12" r="8.5"/><path d="m8 12 2.75 2.75L16.5 9"/>'
  },
  bookmark: {
    label: '书签', category: '阅读',
    markup: '<path class="icon-accent" d="M7 3.5h10A1.5 1.5 0 0 1 18.5 5v6.5h-13V5A1.5 1.5 0 0 1 7 3.5Z" fill="currentColor" fill-opacity=".10" stroke="none"/><path d="M7 3.5h10A1.5 1.5 0 0 1 18.5 5v15.5L12 16.5l-6.5 4V5A1.5 1.5 0 0 1 7 3.5Z"/>'
  },
  settings: {
    label: '设置', category: '操作',
    markup: '<path d="M3.5 6H6M10 6h10.5M3.5 12H14M18 12h2.5M3.5 18H8M12 18h8.5"/><circle cx="8" cy="6" r="2"/><circle cx="16" cy="12" r="2"/><circle cx="10" cy="18" r="2"/>'
  },
  sun: {
    label: '日间', category: '阅读',
    markup: '<circle cx="12" cy="12" r="3.5"/><path d="M12 2.75v2M12 19.25v2M2.75 12h2M19.25 12h2M5.45 5.45l1.4 1.4M17.15 17.15l1.4 1.4M5.45 18.55l1.4-1.4M17.15 6.85l1.4-1.4"/>'
  },
  moon: {
    label: '夜间', category: '阅读',
    markup: '<path d="M20.5 14.5A8.75 8.75 0 0 1 9.5 3.5a8.75 8.75 0 1 0 11 11Z"/>'
  },
  upload: {
    label: '导入', category: '操作',
    markup: '<path d="M12 15V3.5M7.5 8 12 3.5 16.5 8M4 14.5v4a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-4"/>'
  },
  download: {
    label: '导出', category: '操作',
    markup: '<path d="M12 3.5v12M7.5 11l4.5 4.5 4.5-4.5M4 14.5v4a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-4"/>'
  },
  file: {
    label: '文件', category: '管理',
    markup: '<path d="M13.5 3.5H6A1.5 1.5 0 0 0 4.5 5v14A1.5 1.5 0 0 0 6 20.5h12a1.5 1.5 0 0 0 1.5-1.5V9.5Z"/><path d="M13.5 3.5v6h6M8 13h7M8 16.5h5"/>'
  },
  refresh: {
    label: '刷新', category: '操作',
    markup: '<path d="M20 9A8 8 0 0 0 6 6M4 15a8 8 0 0 0 14 3"/><path d="M20 4.5V9h-4.5M4 19.5V15h4.5"/>'
  },
  trash: {
    label: '删除', category: '管理',
    markup: '<path d="M4 6.5h16M9 6.5V4h6v2.5M5.5 6.5l1.05 12.2a2 2 0 0 0 2 1.8h6.9a2 2 0 0 0 2-1.8L18.5 6.5"/><path d="M9.5 10.5v6M14.5 10.5v6"/>'
  },
  edit: {
    label: '编辑', category: '操作',
    markup: '<path d="M14.5 4.5a2.12 2.12 0 0 1 3 0l2 2a2.12 2.12 0 0 1 0 3L9.25 19.75 4 20l.25-5.25Z"/><path d="m12.5 6.5 5 5M4.5 15l4.5 4.5"/>'
  },
  cloud: {
    label: '云同步', category: '状态',
    markup: '<path d="M6.75 19H17a4 4 0 0 0 .2-8C16.7 7.6 14.1 5 11 5S5.15 7.5 4.9 10.7C3.4 11.4 2.5 12.8 2.5 14.55 2.5 17 4.3 19 6.75 19Z"/>'
  },
  wifi: {
    label: '网络连接', category: '状态',
    markup: '<path d="M3 7.5a14 14 0 0 1 18 0M6 11.5a9 9 0 0 1 12 0M9 15.3a4.5 4.5 0 0 1 6 0"/><circle cx="12" cy="19.3" r="1" fill="currentColor" stroke="none"/>'
  },
  offline: {
    label: '离线', category: '状态',
    markup: '<path d="m3.5 3.5 17 17M3.5 7.5a14.5 14.5 0 0 1 5.4-2.6M14.5 5a14.5 14.5 0 0 1 6 2.5M6.5 11.5a9.5 9.5 0 0 1 4.7-1.8M9.5 15.5a4 4 0 0 1 5 0"/><circle cx="12" cy="19.3" r="1" fill="currentColor" stroke="none"/>'
  },
  alert: {
    label: '提示', category: '状态',
    markup: '<path d="M10.4 4.5a1.85 1.85 0 0 1 3.2 0l7.1 12.3a1.85 1.85 0 0 1-1.6 2.8H4.9a1.85 1.85 0 0 1-1.6-2.8Z"/><path d="M12 9v4.5"/><circle cx="12" cy="16.5" r=".7" fill="currentColor" stroke="none"/>'
  },
  clock: {
    label: '阅读时长', category: '个人',
    markup: '<circle cx="12" cy="12" r="8.5"/><path d="M12 7v5l3.5 2.25"/>'
  },
  shuffle: {
    label: '交叉切换', category: '操作',
    markup: '<path d="M3.5 6.5h3c1 0 1.6.4 2.2 1.3l6.6 8.4c.6.9 1.2 1.3 2.2 1.3h3M3.5 17.5h3c1 0 1.6-.4 2.2-1.3l1.4-1.8M13 10l2.3-3.2c.6-.8 1.2-1.3 2.2-1.3h3"/><path d="m17.5 2.5 3 3-3 3M17.5 14.5l3 3-3 3"/>'
  },
  heart: {
    label: '喜欢', category: '个人',
    markup: '<path d="M12 20l-7.1-6.8C2.5 10.9 2.5 7.2 4.8 5.3c2.2-1.8 5.2-1.3 7.2 1.1 2-2.4 5-2.9 7.2-1.1 2.3 1.9 2.3 5.6-.1 7.9Z"/>'
  },
  home: {
    label: '主页', category: '导航',
    markup: '<path d="m3.5 10.5 8.5-7 8.5 7"/><path d="M5.5 9v9.5a2 2 0 0 0 2 2h3v-6h3v6h3a2 2 0 0 0 2-2V9"/>'
  },
  compass: {
    label: '发现', category: '导航',
    markup: '<path class="icon-accent" d="m15.5 8.5-2.5 4.5-4.5 2.5 2.5-4.5Z" fill="currentColor" fill-opacity=".10" stroke="none"/><circle cx="12" cy="12" r="8.5"/><path d="m15.5 8.5-2.5 4.5-4.5 2.5 2.5-4.5Z"/>'
  },
  user: {
    label: '我的', category: '导航',
    markup: '<circle class="icon-accent" cx="12" cy="7.5" r="3.5" fill="currentColor" fill-opacity=".10" stroke="none"/><circle cx="12" cy="7.5" r="3.5"/><path d="M4.5 20c.4-4.2 3-6.5 7.5-6.5s7.1 2.3 7.5 6.5"/>'
  },
  sort: {
    label: '排序', category: '管理',
    markup: '<path d="M4 5h9M4 11h6M4 17h3M18 5v14M15 16l3 3 3-3"/>'
  },
  copy: {
    label: '复制', category: '操作',
    markup: '<rect x="8.5" y="8.5" width="12" height="12" rx="2"/><path d="M15.5 8.5V5.5a2 2 0 0 0-2-2h-8a2 2 0 0 0-2 2v8a2 2 0 0 0 2 2h3"/>'
  },
  quote: {
    label: '摘录', category: '阅读',
    markup: '<path d="M10 6.5H4v6h5c0 2.5-1 4-3 5.5M20 6.5h-6v6h5c0 2.5-1 4-3 5.5"/>'
  },
  play: {
    label: '播放', category: '阅读',
    markup: '<path d="M8 5.75c0-.8.9-1.3 1.6-.9l10 6.25c.65.4.65 1.4 0 1.8l-10 6.25c-.7.4-1.6-.1-1.6-.9Z"/>'
  },
  checkSquare: {
    label: '已选择', category: '状态',
    markup: '<rect x="3.5" y="3.5" width="17" height="17" rx="4"/><path d="m7.5 12 3 3 6-6.5"/>'
  },
  square: {
    label: '未选择', category: '状态',
    markup: '<rect x="3.5" y="3.5" width="17" height="17" rx="4"/>'
  },
  info: {
    label: '信息', category: '状态',
    markup: '<circle cx="12" cy="12" r="8.5"/><path d="M12 10.5v6M10.5 16.5h3"/><circle cx="12" cy="7.5" r=".8" fill="currentColor" stroke="none"/>'
  },
  lock: {
    label: '隐私', category: '状态',
    markup: '<rect x="5" y="10.5" width="14" height="10" rx="2.3"/><path d="M8 10.5v-3a4 4 0 0 1 8 0v3M12 14.5v3"/>'
  },
  archive: {
    label: '归档', category: '管理',
    markup: '<rect x="3.5" y="3.5" width="17" height="5" rx="1.5"/><path d="M5 8.5v10a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-10M9.5 12.5h5"/>'
  },
  undo: {
    label: '撤销', category: '操作',
    markup: '<path d="m8 4.5-4.5 4.5L8 13.5M4 9h10.5a5.75 5.75 0 0 1 0 11.5H9"/>'
  },
  bookshelf: {
    label: '书架', category: '导航',
    markup: '<rect class="icon-accent" x="10" y="3.5" width="4" height="17" rx="1.2" fill="currentColor" fill-opacity=".10" stroke="none"/><rect x="3.5" y="6" width="4" height="14.5" rx="1.2"/><rect x="10" y="3.5" width="4" height="17" rx="1.2"/><rect x="16.5" y="8" width="4" height="12.5" rx="1.2"/><rect x="5" y="9.2" width="1" height=".6" rx=".3" fill="currentColor" stroke="none"/><rect x="11.5" y="6.7" width="1" height=".6" rx=".3" fill="currentColor" stroke="none"/>'
  },
  source: {
    label: '换源', category: '阅读',
    markup: '<rect class="icon-accent" x="3.5" y="3.5" width="6" height="10" rx="1.5" fill="currentColor" fill-opacity=".10" stroke="none"/><rect x="3.5" y="3.5" width="6" height="10" rx="1.5"/><rect x="14.5" y="10.5" width="6" height="10" rx="1.5"/><path d="M12.5 5.5h7M17 3l2.5 2.5L17 8M11.5 18.5h-7M7 16l-2.5 2.5L7 21"/>'
  },
  notes: {
    label: '笔记', category: '阅读',
    markup: '<path class="icon-accent" d="M12.5 3.5v6l2-1.5 2 1.5v-6Z" fill="currentColor" fill-opacity=".10" stroke="none"/><rect x="4.5" y="3.5" width="15" height="17" rx="2"/><path d="M8 3.5v17M12.5 3.5v6l2-1.5 2 1.5v-6M11.5 14.5h5"/>'
  },
  type: {
    label: '排版', category: '阅读',
    markup: '<path d="m3.5 19.5 4.5-15 4.5 15M5 14.5h6M20.5 12.5v7M20.5 16a3.25 3.25 0 1 1-6.5 0 3.25 3.25 0 1 1 6.5 0"/>'
  },
  collection: {
    label: '书源库', category: '管理',
    markup: '<rect x="4" y="7.5" width="16" height="13" rx="2"/><path d="M7 7.5v-2a2 2 0 0 1 2-2h8a2 2 0 0 1 2 2v2M8 12.5h8M8 16.5h5"/>'
  },
  target: {
    label: '阅读目标', category: '个人',
    markup: '<circle class="icon-accent" cx="12" cy="12" r="4.5" fill="currentColor" fill-opacity=".10" stroke="none"/><circle cx="12" cy="12" r="8.5"/><circle cx="12" cy="12" r="4.5"/><circle cx="12" cy="12" r="1" fill="currentColor" stroke="none"/>'
  },
  chart: {
    label: '阅读统计', category: '个人',
    markup: '<rect class="icon-accent" x="16" y="3.5" width="3" height="17" rx="1.2" fill="currentColor" fill-opacity=".10" stroke="none"/><rect x="5" y="12" width="3" height="8.5" rx="1.2"/><rect x="10.5" y="8" width="3" height="12.5" rx="1.2"/><rect x="16" y="3.5" width="3" height="17" rx="1.2"/>'
  },
  conflict: {
    label: '版本差异', category: '状态',
    markup: '<rect class="icon-accent" x="3.5" y="5" width="7" height="14" rx="1.5" fill="currentColor" fill-opacity=".10" stroke="none"/><rect x="3.5" y="5" width="7" height="14" rx="1.5"/><rect x="13.5" y="5" width="7" height="14" rx="1.5"/><path d="M5.5 12h3M15.5 12h3M17 10.5v3"/>'
  }
};


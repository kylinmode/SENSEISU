#ifndef __KSU_H_MANAGER_OBSERVER
#define __KSU_H_MANAGER_OBSERVER

#ifdef CONFIG_KSU_DISABLE_MANAGER
static inline int ksu_observer_init(void)
{
    return 0;
}

static inline void ksu_observer_exit(void)
{
}

static inline void ksu_request_manager_rescan(void)
{
}
#else
int ksu_observer_init(void);
void ksu_observer_exit(void);

/* /data 挂载后补扫一次管理器。
 * LKM 模式下驱动由 first-stage init 加载，track_throne() 在开机约 9 秒就跑了，
 * 那时 /data/app 可能还没就绪；而且它没有重试机制，一次扫不到就永远不认管理器。
 * 用户态每次读驱动信息时调用这里，内部有 3 秒防抖，且已认领时会跳过扫描。 */
void ksu_request_manager_rescan(void);
#endif

#endif // __KSU_H_MANAGER_OBSERVER

// align16k.c —— 把 ELF64 共享库的 PT_LOAD 段重排到 16 KB 页对齐。
//
// 背景：Android 15 起系统会对未按 16 KB 页对齐打包的应用弹兼容性提示；
// 4 KB 对齐的 .so 在 16 KB 页内核上甚至无法加载。预编译 so 没有源码，
// 只能在 ELF 层把每个 LOAD 段整体后移，使
//     p_offset ≡ p_vaddr (mod 0x4000)  且  p_align = 0x4000
// 段内布局保持不变，只调整段在文件中的起点；所有文件级偏移
// （其它 program header、section header、e_shoff）按插入的 padding 同步平移。
//
// 用法：./align16k <lib.so> [more.so...]
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include <elf.h>

#define PAGE 0x4000UL
#define MAX_INS 64

typedef struct { uint64_t off; uint64_t pad; } Ins;

static Ins g_ins[MAX_INS];
static int g_nins;

static int cmp_ins(const void *a, const void *b) {
    const Ins *x = (const Ins *)a, *y = (const Ins *)b;
    return (x->off > y->off) - (x->off < y->off);
}

// 旧文件偏移 x 之前一共插入了多少 padding
static uint64_t pad_before(uint64_t x) {
    uint64_t s = 0;
    for (int i = 0; i < g_nins; i++)
        if (g_ins[i].off <= x) s += g_ins[i].pad;
    return s;
}

static uint8_t *read_file(const char *path, size_t *size) {
    FILE *f = fopen(path, "rb");
    if (!f) { perror(path); return NULL; }
    fseek(f, 0, SEEK_END);
    long n = ftell(f);
    fseek(f, 0, SEEK_SET);
    uint8_t *buf = (uint8_t *)malloc((size_t)n);
    if (!buf) { fclose(f); return NULL; }
    if (fread(buf, 1, (size_t)n, f) != (size_t)n) { fclose(f); free(buf); return NULL; }
    fclose(f);
    *size = (size_t)n;
    return buf;
}

static int process(const char *path) {
    size_t size = 0;
    uint8_t *buf = read_file(path, &size);
    if (!buf) return 1;

    if (size < sizeof(Elf64_Ehdr) || memcmp(buf, ELFMAG, SELFMAG) != 0) {
        fprintf(stderr, "%s: not an ELF\n", path);
        free(buf);
        return 1;
    }
    Elf64_Ehdr *eh = (Elf64_Ehdr *)buf;
    if (eh->e_ident[EI_CLASS] != ELFCLASS64) {
        printf("%s: not ELF64, skipped\n", path);
        free(buf);
        return 0;
    }

    Elf64_Phdr *ph = (Elf64_Phdr *)(buf + eh->e_phoff);

    g_nins = 0;
    uint64_t cum = 0;
    for (int i = 0; i < eh->e_phnum && g_nins < MAX_INS; i++) {
        if (ph[i].p_type != PT_LOAD) continue;
        uint64_t off = ph[i].p_offset, va = ph[i].p_vaddr;
        if (off == 0 && va == 0) continue;                 // ELF 头所在段不能前移
        // 判断必须基于「插入前面的 padding 之后」的新位置
        uint64_t new_off = off + cum;
        if ((new_off % PAGE) == (va % PAGE) && ph[i].p_align >= PAGE) continue;
        uint64_t pad = (va % PAGE + PAGE - (new_off % PAGE)) % PAGE;
        if (pad == 0) pad = PAGE;                          // 起点必须严格前移
        g_ins[g_nins].off = off;
        g_ins[g_nins].pad = pad;
        g_nins++;
        cum += pad;
    }

    if (g_nins == 0) {
        printf("%s: already 16K aligned\n", path);
        free(buf);
        return 0;
    }
    qsort(g_ins, (size_t)g_nins, sizeof(Ins), cmp_ins);

    uint64_t total = 0;
    for (int i = 0; i < g_nins; i++) total += g_ins[i].pad;

    uint8_t *out = (uint8_t *)calloc(1, size + (size_t)total);
    if (!out) { free(buf); return 1; }

    size_t in_pos = 0, out_pos = 0;
    for (int i = 0; i < g_nins; i++) {
        size_t seg = (size_t)(g_ins[i].off - in_pos);
        memcpy(out + out_pos, buf + in_pos, seg);
        out_pos += seg;
        in_pos += seg;
        out_pos += (size_t)g_ins[i].pad;                    // calloc 已置 0
    }
    memcpy(out + out_pos, buf + in_pos, size - in_pos);

    eh = (Elf64_Ehdr *)out;
    ph = (Elf64_Phdr *)(out + eh->e_phoff);

    if (eh->e_shoff) {
        // 关键：section header 表自身也在文件里，它的新位置要先算出来，
        // 否则会拿旧偏移去新缓冲里读，读到错位的表头。
        Elf64_Off new_shoff = eh->e_shoff + (Elf64_Off)pad_before(eh->e_shoff);
        Elf64_Shdr *sh = (Elf64_Shdr *)(out + new_shoff);
        for (int i = 0; i < eh->e_shnum; i++) {
            if (sh[i].sh_offset) sh[i].sh_offset += (Elf64_Off)pad_before(sh[i].sh_offset);
        }
        eh->e_shoff = new_shoff;
    }

    for (int i = 0; i < eh->e_phnum; i++) {
        if (ph[i].p_type == PT_NULL) continue;
        if (ph[i].p_offset) ph[i].p_offset += (Elf64_Off)pad_before(ph[i].p_offset);
        if (ph[i].p_type == PT_LOAD && ph[i].p_align < PAGE) ph[i].p_align = PAGE;
    }

    FILE *f = fopen(path, "wb");
    if (!f) { perror(path); free(out); free(buf); return 1; }
    fwrite(out, 1, size + (size_t)total, f);
    fclose(f);

    printf("%s: +%llu bytes, %d segments realigned\n", path, (unsigned long long)total, g_nins);
    free(out);
    free(buf);
    return 0;
}

int main(int argc, char **argv) {
    if (argc < 2) { fprintf(stderr, "usage: %s <lib.so>...\n", argv[0]); return 2; }
    int rc = 0;
    for (int i = 1; i < argc; i++) rc |= process(argv[i]);
    return rc;
}

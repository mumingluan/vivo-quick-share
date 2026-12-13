#!/bin/bash
set -eu
# Standalone local build. Use a disposable Linux container with inputs in /m.
mkdir -p /work/scripts/{mod,include}
cd /work
if ! test -f include/generated/autoconf.h; then
 tar xf /m/kh.tar
 tar xzf /m/mod.tar.gz -C scripts/mod
 tar xzf /m/include.tar.gz -C scripts/include
fi
n=iqoo_wonder_link
cp /m/$n.c .
cp /m/module-common.c scripts/
inc="-I./arch/arm64/include -I./arch/arm64/include/generated -I./include -I./arch/arm64/include/uapi -I./arch/arm64/include/generated/uapi -I./include/uapi -I./include/generated/uapi -include ./include/linux/compiler-version.h -include ./include/linux/kconfig.h -include ./include/linux/compiler_types.h"
cc="clang-19 --target=aarch64-linux-gnu -nostdinc -isystem $(clang-19 -print-resource-dir)/include $inc -D__KERNEL__ -std=gnu11 -fno-pic -fno-common -ffreestanding -fno-delete-null-pointer-checks -fshort-wchar -fno-strict-aliasing -fno-strict-overflow -mno-implicit-float -mgeneral-regs-only -fno-omit-frame-pointer -mno-omit-leaf-frame-pointer -fno-unwind-tables -fasynchronous-unwind-tables -mbranch-protection=pac-ret -ffixed-x18 -fsanitize=kcfi -fsanitize-cfi-icall-experimental-normalize-integers -fstack-protector-strong -mstack-protector-guard=sysreg -mstack-protector-guard-reg=sp_el0 -mstack-protector-guard-offset=$(awk '/^#define TSK_STACK_CANARY /{print $3}' include/generated/asm-offsets.h) -O2 -Wno-gnu-variable-sized-type-not-at-end -Wno-address-of-packed-member -Wno-unknown-warning-option"
if ! test -f scripts/mod/modpost; then
 gcc -O2 -o scripts/mod/mk_elfconfig scripts/mod/mk_elfconfig.c
 $cc -c scripts/mod/empty.c -o empty.o
 scripts/mod/mk_elfconfig < empty.o > scripts/mod/elfconfig.h
 $cc -S scripts/mod/devicetable-offsets.c -o dt.s
 sed -n 's/.*->\([A-Z_a-z0-9]*\) [#$]*\([0-9]*\) .*/#define \1 \2/p' dt.s > scripts/mod/devicetable-offsets.h
 gcc -O2 -Iscripts/include -o scripts/mod/modpost scripts/mod/{modpost,file2alias,sumversion,symsearch}.c
fi
flags="-DMODULE -DKBUILD_MODNAME=\"$n\" -D__KBUILD_MODNAME=kmod_$n -DKBUILD_BASENAME=\"$n\" -DKBUILD_MODFILE=\"$n\""
$cc $flags -c $n.c -o $n.o
echo "$n.o" > $n.mod
echo "source_$n.o := $n.c" > .$n.o.cmd
scripts/mod/modpost -M -m -b -E -e -i /m/Module.symvers -o Module.symvers $n.o
$cc $flags -c $n.mod.c -o $n.mod.o
$cc $flags -c scripts/module-common.c -o module-common.o
$cc -E -P -D__ASSEMBLY__ -DLINKER_SCRIPT -x assembler-with-cpp /m/module.lds.S -o module.lds
ld.lld-19 -EL -maarch64elf -r --build-id=sha1 -T module.lds -o $n.ko $n.o $n.mod.o module-common.o
llvm-nm-19 -u $n.ko
cp $n.ko /m/

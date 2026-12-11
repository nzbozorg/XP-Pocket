/* Original test image. BIOS loads four 512-byte sectors at 0000:7c00. */
.code16
.global _start
_start:
    ljmp $0, $boot
boot:
    cli
    xor %ax,%ax
    mov %ax,%ds
    mov %ax,%es
    mov %ax,%ss
    mov $0x7c00,%sp
    sti
    xor %dx,%dx
    mov $0x00e3,%ax /* COM1: 9600 baud, 8N1 */
    int $0x14
    mov $0x0201,%ax
    call disk_io
    jc failed
    cmpw $0x5850,0x8000
    je persisted
    mov $first_message,%si
    mov $1,%bl
    call screen
    xor %ax,%ax
    int $0x16
    cmp $'w',%al
    jne failed
    movw $0x5850,0x8000
    mov $0x0301,%ax
    call disk_io
    jc failed
    mov $written_message,%si
    mov $2,%bl
    jmp show
persisted:
    mov $saved_message,%si
    mov $3,%bl
    jmp show
failed:
    mov $failure_message,%si
    mov $4,%bl
show:
    call screen
idle:
    hlt
    jmp idle
disk_io:
    xor %dx,%dx
    mov $0x80,%dl
    mov $2,%cx
    mov $0x8000,%bx
    int $0x13
    ret
screen:
    push %bx
    mov $0x0013,%ax
    int $0x10
    pop %bx
    push %es
    mov $0xa000,%ax
    mov %ax,%es
    mov %bl,%al
    xor %di,%di
    mov $3200,%cx
    cld
    rep stosb
    pop %es
1:  lodsb
    test %al,%al
    jz 2f
    push %ax
    push %si
    xor %dx,%dx
    mov $1,%ah
    int $0x14
    pop %si
    pop %ax
    mov $0x0e,%ah
    mov $15,%bx
    push %si
    int $0x10
    pop %si
    jmp 1b
2:  xor %dx,%dx
    mov $0x010a,%ax
    int $0x14
    ret
first_message: .asciz "XP Pocket diagnostic: press W"
written_message: .asciz "Disk marker written"
saved_message: .asciz "Disk marker survived restart"
failure_message: .asciz "Diagnostic failed"
.org 510
.word 0xaa55
.org 2048

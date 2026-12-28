local total = price * count
        + delivery
        + tax

if total > limit
        and not customer.trusted
        or customer.blocked then
    print("The order of " .. customer.name
            .. " costs " .. total)
end

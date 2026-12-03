# Layer 2 for Ruby: require each generated module in this process (rescuing each
# failure) and check it defines its class. Run with warnings on, under bundler, by
# `./gradlew :ruby:buildCheck`:
#
#   bundle exec ruby -w build_check.rb

generated = File.join(__dir__, 'generated')
$LOAD_PATH.unshift(generated)
modules = Dir[File.join(generated, '*.rb')].map { |f| File.basename(f, '.rb') }.sort
abort 'no generated Ruby files; run: ./gradlew :ruby:kscCompile' if modules.empty?

bad = 0
modules.each do |m|
  cls = m.split('_').map { |p| p[0].upcase + p[1..] }.join
  begin
    require m
    Object.const_get(cls)
  rescue Exception => e
    warn "#{m}: #{e.class}: #{e.message.lines.first}"
    bad += 1
  end
end
puts "loaded #{modules.size - bad} of #{modules.size} modules"
exit(bad.zero? ? 0 : 1)
